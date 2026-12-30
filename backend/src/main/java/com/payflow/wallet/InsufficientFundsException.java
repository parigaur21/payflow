package com.payflow.wallet;

public class InsufficientFundsException extends RuntimeException {
    public InsufficientFundsException() {
        super("Not enough balance");
    }
}
