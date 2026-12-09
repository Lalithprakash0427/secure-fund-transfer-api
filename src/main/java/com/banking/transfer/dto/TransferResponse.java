package com.banking.transfer.dto;

import com.banking.transfer.model.TransactionStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record TransferResponse(
        UUID transactionId,
        String referenceId,
        String sourceAccountNumber,
        String destinationAccountNumber,
        BigDecimal amount,
        String currency,
        TransactionStatus status,
        String description,
        Instant createdAt
) {
}
