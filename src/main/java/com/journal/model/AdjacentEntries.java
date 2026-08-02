package com.journal.model;

import java.time.LocalDate;

public record AdjacentEntries(LocalDate previous, LocalDate next) {
}
