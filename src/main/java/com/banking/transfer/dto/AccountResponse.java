package com.banking.transfer.dto;

import com.banking.transfer.model.AccountStatus;

import java.math.BigDecimal;

public record AccountResponse(
        String accountNumber,
        String holderName,
        BigDecimal balance,
        String currency,
        AccountStatus status
) {
}
