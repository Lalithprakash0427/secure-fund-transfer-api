package com.banking.transfer.service;

import com.banking.transfer.dto.AccountResponse;
import com.banking.transfer.exception.AccountNotFoundException;
import com.banking.transfer.mapper.TransferMapper;
import com.banking.transfer.repository.AccountRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AccountService {

    private final AccountRepository accountRepository;

    public AccountService(AccountRepository accountRepository) {
        this.accountRepository = accountRepository;
    }

    @Transactional(readOnly = true)
    public AccountResponse getAccount(String accountNumber) {
        return accountRepository.findByAccountNumber(accountNumber)
                .map(TransferMapper::toResponse)
                .orElseThrow(() -> new AccountNotFoundException(accountNumber));
    }
}
