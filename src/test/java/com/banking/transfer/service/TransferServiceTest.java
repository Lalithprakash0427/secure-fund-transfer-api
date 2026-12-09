package com.banking.transfer.service;

import com.banking.transfer.dto.TransferRequest;
import com.banking.transfer.dto.TransferResponse;
import com.banking.transfer.exception.AccountNotFoundException;
import com.banking.transfer.exception.IdempotencyConflictException;
import com.banking.transfer.exception.InsufficientFundsException;
import com.banking.transfer.exception.InvalidTransferException;
import com.banking.transfer.model.Account;
import com.banking.transfer.model.AccountStatus;
import com.banking.transfer.model.Transaction;
import com.banking.transfer.model.TransactionStatus;
import com.banking.transfer.repository.AccountRepository;
import com.banking.transfer.repository.TransactionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Unit tests for the business logic of {@link TransferService}.
 * <p>
 * Note: Mockito cannot execute a real database rollback. These tests prove that
 * (a) the service aborts with an exception at the right moment, (b) no ledger entry
 * is written on failure, and (c) the method is configured to roll back on any exception.
 * The actual ROLLBACK against PostgreSQL is verified in
 * {@code TransferServiceIntegrationTest} (Testcontainers).
 */
@ExtendWith(MockitoExtension.class)
class TransferServiceTest {

    private static final String ALICE = "ACC1000001";
    private static final String BOB = "ACC2000002";

    @Mock
    private AccountRepository accountRepository;

    @Mock
    private TransactionRepository transactionRepository;

    @InjectMocks
    private TransferService transferService;

    private Account alice;
    private Account bob;

    @BeforeEach
    void setUp() {
        alice = new Account(ALICE, "Alice Johnson", new BigDecimal("500.00"), "USD");
        bob = new Account(BOB, "Bob Smith", new BigDecimal("100.00"), "USD");
    }

    // ------------------------------------------------------------------ success

    @Test
    @DisplayName("Successful transfer debits source, credits destination and records a COMPLETED transaction")
    void transfer_success() {
        stubNoExistingTransfer();
        stubAccountLocks();
        when(transactionRepository.save(any(Transaction.class))).thenAnswer(inv -> inv.getArgument(0));

        TransferResponse response = transferService.transfer(request("REF-1", ALICE, BOB, "150.00"));

        assertThat(alice.getBalance()).isEqualByComparingTo("350.00");
        assertThat(bob.getBalance()).isEqualByComparingTo("250.00");
        assertThat(response.status()).isEqualTo(TransactionStatus.COMPLETED);
        assertThat(response.sourceAccountNumber()).isEqualTo(ALICE);
        assertThat(response.destinationAccountNumber()).isEqualTo(BOB);
        assertThat(response.amount()).isEqualByComparingTo("150.00");

        ArgumentCaptor<Transaction> captor = ArgumentCaptor.forClass(Transaction.class);
        verify(transactionRepository).save(captor.capture());
        assertThat(captor.getValue().getReferenceId()).isEqualTo("REF-1");
        assertThat(captor.getValue().getStatus()).isEqualTo(TransactionStatus.COMPLETED);

        InOrder order = inOrder(accountRepository, transactionRepository);
        order.verify(accountRepository).saveAndFlush(alice);
        order.verify(accountRepository).saveAndFlush(bob);
        order.verify(transactionRepository).save(any(Transaction.class));
    }

    @Test
    @DisplayName("Locks are always acquired in account-number order to prevent deadlocks")
    void transfer_locksAccountsInDeterministicOrder() {
        stubNoExistingTransfer();
        stubAccountLocks();
        when(transactionRepository.save(any(Transaction.class))).thenAnswer(inv -> inv.getArgument(0));

        // Bob -> Alice (reverse direction): Alice (lower number) must still be locked first.
        transferService.transfer(request("REF-2", BOB, ALICE, "50.00"));

        InOrder order = inOrder(accountRepository);
        order.verify(accountRepository).findByAccountNumberForUpdate(ALICE);
        order.verify(accountRepository).findByAccountNumberForUpdate(BOB);
        assertThat(bob.getBalance()).isEqualByComparingTo("50.00");
        assertThat(alice.getBalance()).isEqualByComparingTo("550.00");
    }

    // ------------------------------------------------------------------ failures / rollback

    @Test
    @DisplayName("Insufficient funds: exception thrown, nothing persisted, balances untouched")
    void transfer_insufficientFunds() {
        stubNoExistingTransfer();
        stubAccountLocks();

        assertThatThrownBy(() -> transferService.transfer(request("REF-3", ALICE, BOB, "600.00")))
                .isInstanceOf(InsufficientFundsException.class);

        assertThat(alice.getBalance()).isEqualByComparingTo("500.00");
        assertThat(bob.getBalance()).isEqualByComparingTo("100.00");
        verify(accountRepository, never()).saveAndFlush(any(Account.class));
        verify(transactionRepository, never()).save(any(Transaction.class));
    }

    @Test
    @DisplayName("Debit succeeds but credit fails: exception propagates (=> rollback) and no ledger entry is written")
    void transfer_creditFailsAfterDebit() {
        stubNoExistingTransfer();
        stubAccountLocks();
        when(accountRepository.saveAndFlush(alice)).thenReturn(alice);
        when(accountRepository.saveAndFlush(bob)).thenThrow(new DataIntegrityViolationException("credit failed"));

        assertThatThrownBy(() -> transferService.transfer(request("REF-4", ALICE, BOB, "100.00")))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("credit failed");

        // The debit was attempted, but the exception leaves the @Transactional method,
        // so Spring issues ROLLBACK. Crucially, no COMPLETED ledger entry was created.
        verify(accountRepository).saveAndFlush(alice);
        verify(transactionRepository, never()).save(any(Transaction.class));
    }

    @Test
    @DisplayName("transfer() is configured to roll back for every exception type")
    void transfer_isTransactionalWithRollbackForAllExceptions() throws NoSuchMethodException {
        Transactional tx = TransferService.class
                .getMethod("transfer", TransferRequest.class)
                .getAnnotation(Transactional.class);

        assertThat(tx).isNotNull();
        assertThat(tx.rollbackFor()).contains(Exception.class);
        assertThat(tx.readOnly()).isFalse();
    }

    @Test
    @DisplayName("Unknown source account -> AccountNotFoundException, no changes")
    void transfer_sourceNotFound() {
        stubNoExistingTransfer();
        when(accountRepository.findByAccountNumberForUpdate(ALICE)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> transferService.transfer(request("REF-5", ALICE, BOB, "10.00")))
                .isInstanceOf(AccountNotFoundException.class)
                .hasMessageContaining(ALICE);

        verify(accountRepository, never()).saveAndFlush(any(Account.class));
        verify(transactionRepository, never()).save(any(Transaction.class));
    }

    @Test
    @DisplayName("Unknown destination account -> AccountNotFoundException, source balance untouched")
    void transfer_destinationNotFound() {
        stubNoExistingTransfer();
        when(accountRepository.findByAccountNumberForUpdate(ALICE)).thenReturn(Optional.of(alice));
        when(accountRepository.findByAccountNumberForUpdate(BOB)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> transferService.transfer(request("REF-6", ALICE, BOB, "10.00")))
                .isInstanceOf(AccountNotFoundException.class)
                .hasMessageContaining(BOB);

        assertThat(alice.getBalance()).isEqualByComparingTo("500.00");
        verify(accountRepository, never()).saveAndFlush(any(Account.class));
        verify(transactionRepository, never()).save(any(Transaction.class));
    }

    @Test
    @DisplayName("Transfer to the same account is rejected before touching the database")
    void transfer_sameAccount() {
        assertThatThrownBy(() -> transferService.transfer(request("REF-7", ALICE, ALICE, "10.00")))
                .isInstanceOf(InvalidTransferException.class);

        verifyNoInteractions(accountRepository, transactionRepository);
    }

    @Test
    @DisplayName("Frozen account cannot take part in a transfer")
    void transfer_inactiveAccount() {
        alice.changeStatus(AccountStatus.FROZEN);
        stubNoExistingTransfer();
        stubAccountLocks();

        assertThatThrownBy(() -> transferService.transfer(request("REF-8", ALICE, BOB, "10.00")))
                .isInstanceOf(InvalidTransferException.class)
                .hasMessageContaining("not active");

        verify(accountRepository, never()).saveAndFlush(any(Account.class));
    }

    @Test
    @DisplayName("Cross-currency transfer is rejected")
    void transfer_currencyMismatch() {
        bob = new Account(BOB, "Bob Smith", new BigDecimal("100.00"), "EUR");
        stubNoExistingTransfer();
        stubAccountLocks();

        assertThatThrownBy(() -> transferService.transfer(request("REF-9", ALICE, BOB, "10.00")))
                .isInstanceOf(InvalidTransferException.class)
                .hasMessageContaining("Cross-currency");

        verify(accountRepository, never()).saveAndFlush(any(Account.class));
    }

    @Test
    @DisplayName("Amount with more than 2 decimals is rejected")
    void transfer_invalidScale() {
        assertThatThrownBy(() -> transferService.transfer(request("REF-10", ALICE, BOB, "10.001")))
                .isInstanceOf(InvalidTransferException.class);

        verifyNoInteractions(accountRepository, transactionRepository);
    }

    // ------------------------------------------------------------------ idempotency

    @Test
    @DisplayName("Replaying the same referenceId returns the original result without moving money again")
    void transfer_idempotentReplay() {
        Transaction original = new Transaction("REF-11", alice, bob, new BigDecimal("150.00"),
                "USD", null, TransactionStatus.COMPLETED);
        when(transactionRepository.findByReferenceId("REF-11")).thenReturn(Optional.of(original));

        TransferResponse response = transferService.transfer(request("REF-11", ALICE, BOB, "150.00"));

        assertThat(response.referenceId()).isEqualTo("REF-11");
        assertThat(response.status()).isEqualTo(TransactionStatus.COMPLETED);
        assertThat(alice.getBalance()).isEqualByComparingTo("500.00");
        verify(accountRepository, never()).findByAccountNumberForUpdate(any());
        verify(transactionRepository, never()).save(any(Transaction.class));
    }

    @Test
    @DisplayName("Reusing a referenceId with a different payload is a conflict")
    void transfer_idempotencyConflict() {
        Transaction original = new Transaction("REF-12", alice, bob, new BigDecimal("150.00"),
                "USD", null, TransactionStatus.COMPLETED);
        when(transactionRepository.findByReferenceId("REF-12")).thenReturn(Optional.of(original));

        assertThatThrownBy(() -> transferService.transfer(request("REF-12", ALICE, BOB, "999.00")))
                .isInstanceOf(IdempotencyConflictException.class);

        verify(accountRepository, never()).findByAccountNumberForUpdate(any());
    }

    // ------------------------------------------------------------------ helpers

    private void stubNoExistingTransfer() {
        when(transactionRepository.findByReferenceId(any())).thenReturn(Optional.empty());
    }

    private void stubAccountLocks() {
        when(accountRepository.findByAccountNumberForUpdate(ALICE)).thenReturn(Optional.of(alice));
        when(accountRepository.findByAccountNumberForUpdate(BOB)).thenReturn(Optional.of(bob));
    }

    private static TransferRequest request(String ref, String from, String to, String amount) {
        return new TransferRequest(ref, from, to, new BigDecimal(amount), "test transfer");
    }
}
