package com.runway.accounts.service;

public class AccountNameAlreadyExistsException extends RuntimeException {

    public AccountNameAlreadyExistsException(String name) {
        super("An account named '" + name + "' already exists.");
    }
}