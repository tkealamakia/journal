package com.journal.repository;

import java.time.LocalDate;

public class EntryAlreadyExistsException extends RuntimeException {

    public EntryAlreadyExistsException(LocalDate date) {
        super("Entry already exists for date: " + date);
    }
}
