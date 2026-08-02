package com.journal.model;

import java.time.LocalDate;

public record JournalEntry(LocalDate date, String body, boolean weekdayMismatch) {
}
