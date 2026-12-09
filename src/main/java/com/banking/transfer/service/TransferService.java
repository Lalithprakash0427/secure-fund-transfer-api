package com.banking.transfer.service;

import com.banking.transfer.dto.TransferRequest;
import com.banking.transfer.dto.TransferResponse;
import com.banking.transfer.exception.AccountNotFoundException;
import com.banking.transfer.exception.IdempotencyConflictException;
import com.banking.transfer.exception.InvalidTransferException;
import com.banking.transfer.exception.TransferNotFoundException;
import com.banking.transfer.mapper.TransferMapper;
import com.banking.transfer.model.Account;
import com.banking.transfer.model.Transaction;
import com.banking.transfer.model.TransactionStatus;
import com.banking.transfer.repository.AccountRepository;
import com.banking.transfer.repository.TransactionRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.Optional;

@Service
public class TransferService {

    private static final Logger log = LoggerFactory.getLogger(TransferService.class);

    private final AccountRepository accountRepository;
    private final TransactionRepository transactionRepository;

    public TransferService(AccountRepository accountRepository, TransactionRepository transactionRepository) {
        this.accountRepository = accountRepository;
        this.transactionRepository = transactionRepository;
    }

    /**
     * Atomically moves money between two accounts.
     * <ul>
     *   <li><b>Atomicity</b>: debit, credit and ledger entry share one DB transaction;
     *       any exception (checked or unchecked) rolls all of it back.</li>
     *   <li><b>Isolation</b>: both rows are locked with SELECT ... FOR UPDATE, always in
     *       account-number order, so opposite-direction transfers cannot deadlock.</li>
     *   <li><b>Idempotency</b>: a repeated referenceId returns the original result and
     *       never moves money twice (the unique constraint is the final safety net).</li>
     * </ul>
     */
    @Transactional(rollbackFor = Exception.class)
    public TransferResponse transfer(TransferRequest request) {
        BigDecimal amount = normalise(request.amount());

        if (request.sourceAccountNumber().equals(request.destinationAccountNumber())) {
            throw new InvalidTransferException("Source and destination accounts must be different");
        }

        Optional<Transaction> existing = transactionRepository.findByReferenceId(request.referenceId());
        if (existing.isPresent()) {
            return replay(existing.get(), request, amount);
        }

        // Deterministic lock ordering prevents deadlocks between A->B and B->A transfers.
        boolean sourceFirst = request.sourceAccountNumber().compareTo(request.destinationAccountNumber()) < 0;
        String firstNumber = sourceFirst ? request.sourceAccountNumber() : request.destinationAccountNumber();
        String secondNumber = sourceFirst ? request.destinationAccountNumber() : request.sourceAccountNumber();

        Account first = lockAccount(firstNumber);
        Account second = lockAccount(secondNumber);
        Account source = sourceFirst ? first : second;
        Account destination = sourceFirst ? second : first;

        assertActive(source);
        assertActive(destination);
        if (!source.getCurrency().equals(destination.getCurrency())) {
            throw new InvalidTransferException("Cross-currency transfers are not supported");
        }

        source.debit(amount);          // throws InsufficientFundsException before anything is persisted
        destination.credit(amount);

        // Flush explicitly so a failure on the second statement still surfaces inside this
        // transaction and rolls back the first (already flushed) debit.
        accountRepository.saveAndFlush(source);
        accountRepository.saveAndFlush(destination);

        Transaction saved = transactionRepository.save(new Transaction(
                request.referenceId(), source, destination, amount,
                source.getCurrency(), request.description(), TransactionStatus.COMPLETED));

        log.info("Transfer {} completed: {} -> {} amount {} {}",
                request.referenceId(), source.getAccountNumber(), destination.getAccountNumber(),
                amount, source.getCurrency());
        return TransferMapper.toResponse(saved);
    }

    @Transactional(readOnly = true)
    public TransferResponse getTransfer(String referenceId) {
        return transactionRepository.findByReferenceId(referenceId)
                .map(TransferMapper::toResponse)
                .orElseThrow(() -> new TransferNotFoundException(referenceId));
    }

    private Account lockAccount(String accountNumber) {
        return accountRepository.findByAccountNumberForUpdate(accountNumber)
                .orElseThrow(() -> new AccountNotFoundException(accountNumber));
    }

    private static void assertActive(Account account) {
        if (!account.isActive()) {
            throw new InvalidTransferException("Account " + account.getAccountNumber() + " is not active");
        }
    }

    private static BigDecimal normalise(BigDecimal amount) {
        if (amount == null || amount.signum() <= 0 || amount.scale() > 2) {
            throw new InvalidTransferException("Amount must be positive with at most 2 decimal places");
        }
        return amount.setScale(2);
    }

    private TransferResponse replay(Transaction existing, TransferRequest request, BigDecimal amount) {
        boolean samePayload =
                existing.getSourceAccount().getAccountNumber().equals(request.sourceAccountNumber())
                        && existing.getDestinationAccount().getAccountNumber().equals(request.destinationAccountNumber())
                        && existing.getAmount().compareTo(amount) == 0;
        if (!samePayload) {
            throw new IdempotencyConflictException(request.referenceId());
        }
        log.info("Transfer {} replayed (idempotent)", request.referenceId());
        return TransferMapper.toResponse(existing);
    }
}
