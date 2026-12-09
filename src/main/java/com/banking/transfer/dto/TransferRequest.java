package com.banking.transfer.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

/**
 * @param referenceId client-generated idempotency key (e.g. a UUID). Re-sending the
 *                    same key never moves money twice.
 */
public record TransferRequest(

        @NotBlank(message = "referenceId is required")
        @Size(max = 64, message = "referenceId must be at most 64 characters")
        String referenceId,

        @NotBlank(message = "sourceAccountNumber is required")
        @Pattern(regexp = "^[A-Z0-9]{6,20}$", message = "sourceAccountNumber must be 6-20 uppercase alphanumeric characters")
        String sourceAccountNumber,

        @NotBlank(message = "destinationAccountNumber is required")
        @Pattern(regexp = "^[A-Z0-9]{6,20}$", message = "destinationAccountNumber must be 6-20 uppercase alphanumeric characters")
        String destinationAccountNumber,

        @NotNull(message = "amount is required")
        @DecimalMin(value = "0.01", message = "amount must be at least 0.01")
        @Digits(integer = 15, fraction = 2, message = "amount allows up to 15 integer and 2 fraction digits")
        BigDecimal amount,

        @Size(max = 255, message = "description must be at most 255 characters")
        String description
) {
}
