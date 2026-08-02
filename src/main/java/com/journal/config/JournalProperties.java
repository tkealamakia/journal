package com.journal.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "journal")
public record JournalProperties(String baseDir) {
}
