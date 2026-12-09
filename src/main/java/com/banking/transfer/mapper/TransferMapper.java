package com.banking.transfer.mapper;

import com.banking.transfer.dto.AccountResponse;
import com.banking.transfer.dto.TransferResponse;
import com.banking.transfer.model.Account;
import com.banking.transfer.model.Transaction;

/** Entity -> DTO mapping. Entities never leave the service layer. */
public final class TransferMapper {

    private TransferMapper() {
    }

    public static TransferResponse toResponse(Transaction tx) {
        return new TransferResponse(
                tx.getId(),
                tx.getReferenceId(),
                tx.getSourceAccount().getAccountNumber(),
                tx.getDestinationAccount().getAccountNumber(),
                tx.getAmount(),
                tx.getCurrency(),
                tx.getStatus(),
                tx.getDescription(),
                tx.getCreatedAt());
    }

    public static AccountResponse toResponse(Account account) {
        return new AccountResponse(
                account.getAccountNumber(),
                account.getHolderName(),
                account.getBalance(),
                account.getCurrency(),
                account.getStatus());
    }
}
