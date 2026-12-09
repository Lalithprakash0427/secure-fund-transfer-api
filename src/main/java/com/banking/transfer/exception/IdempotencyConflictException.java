package com.banking.transfer.exception;

public class IdempotencyConflictException extends RuntimeException {

    public IdempotencyConflictException(String referenceId) {
        super("referenceId '" + referenceId + "' was already used for a different transfer");
    }
}
