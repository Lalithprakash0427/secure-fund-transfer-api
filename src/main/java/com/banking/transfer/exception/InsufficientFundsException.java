package com.banking.transfer.exception;

public class InsufficientFundsException extends RuntimeException {

    /** Deliberately does not echo the balance back to the caller. */
    public InsufficientFundsException(String accountNumber) {
        super("Insufficient funds in account " + accountNumber);
    }
}
