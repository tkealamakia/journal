package com.journal.repository;

import com.journal.model.AdjacentEntries;
import com.journal.model.JournalEntry;
import com.journal.model.SearchResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;

@Component
public class SearchService {

    private static final Logger log = LoggerFactory.getLogger(SearchService.class);
    private static final int SNIPPET_RADIUS = 40;

    private final MonthFileParser parser;
    private final MonthFileNameResolver fileNameResolver;

    public SearchService(MonthFileParser parser, MonthFileNameResolver fileNameResolver) {
        this.parser = parser;
        this.fileNameResolver = fileNameResolver;
    }

    public List<SearchResult> search(Path baseDir, String query) throws IOException {
        if (query.isBlank()) {
            return List.of();
        }

        String needle = query.toLowerCase(Locale.ROOT);
        List<SearchResult> results = new ArrayList<>();
        forEachEntryInArchive(baseDir, entry -> {
            int index = entry.body().toLowerCase(Locale.ROOT).indexOf(needle);
            if (index >= 0) {
                results.add(new SearchResult(entry.date(), snippet(entry.body(), index, query.length())));
            }
        });
        return results;
    }

    /**
     * Finds the nearest entry strictly before and strictly after the given date, across the
     * whole archive — for the entry page's previous/next navigation. Either side is null if
     * there's no entry in that direction.
     */
    public AdjacentEntries findAdjacent(Path baseDir, LocalDate date) throws IOException {
        LocalDate[] previous = new LocalDate[1];
        LocalDate[] next = new LocalDate[1];

        forEachEntryInArchive(baseDir, entry -> {
            LocalDate d = entry.date();
            if (d.isBefore(date) && (previous[0] == null || d.isAfter(previous[0]))) {
                previous[0] = d;
            }
            if (d.isAfter(date) && (next[0] == null || d.isBefore(next[0]))) {
                next[0] = d;
            }
        });

        return new AdjacentEntries(previous[0], next[0]);
    }

    /**
     * Walks every recognized entry across the whole archive, in chronological order. A file
     * that can't be read (permissions, unexpected encoding, etc.) is skipped rather than
     * failing the whole scan.
     */
    private void forEachEntryInArchive(Path baseDir, Consumer<JournalEntry> action) throws IOException {
        if (!Files.isDirectory(baseDir)) {
            return;
        }
        for (Path yearDir : fileNameResolver.listYearDirectories(baseDir)) {
            Map<YearMonth, Path> monthFiles = fileNameResolver.resolveYearDirectory(yearDir);
            List<Path> sortedFiles = monthFiles.entrySet().stream()
                    .sorted(Map.Entry.comparingByKey())
                    .map(Map.Entry::getValue)
                    .toList();
            for (Path file : sortedFiles) {
                List<JournalEntry> entries;
                try {
                    entries = parser.parseFile(file);
                } catch (IOException e) {
                    log.warn("Skipping file that could not be read: {}", file, e);
                    continue;
                }
                entries.forEach(action);
            }
        }
    }

    private String snippet(String body, int matchIndex, int matchLength) {
        int start = Math.max(0, matchIndex - SNIPPET_RADIUS);
        int end = Math.min(body.length(), matchIndex + matchLength + SNIPPET_RADIUS);
        String snippet = body.substring(start, end).replace("\n", " ").strip();
        return (start > 0 ? "…" : "") + snippet + (end < body.length() ? "…" : "");
    }
}
