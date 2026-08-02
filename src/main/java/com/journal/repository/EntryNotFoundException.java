package com.journal.repository;

import java.time.LocalDate;

public class EntryNotFoundException extends RuntimeException {

    public EntryNotFoundException(LocalDate date) {
        super("No entry found for date: " + date);
    }
}
