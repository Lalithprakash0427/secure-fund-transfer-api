package com.banking.transfer.exception;

public class TransferNotFoundException extends RuntimeException {

    public TransferNotFoundException(String referenceId) {
        super("Transfer not found: " + referenceId);
    }
}
