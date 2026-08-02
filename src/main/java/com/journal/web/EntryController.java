package com.journal.web;

import com.journal.config.JournalProperties;
import com.journal.model.AdjacentEntries;
import com.journal.model.EntrySummary;
import com.journal.model.JournalEntry;
import com.journal.model.SearchResult;
import com.journal.repository.EntryAlreadyExistsException;
import com.journal.repository.EntryNotFoundException;
import com.journal.repository.EntrySerializer;
import com.journal.repository.MonthFileNameResolver;
import com.journal.repository.MonthFileParser;
import com.journal.repository.SearchService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;

@RestController
public class EntryController {

    private final JournalProperties journalProperties;
    private final MonthFileNameResolver fileNameResolver;
    private final MonthFileParser parser;
    private final EntrySerializer serializer;
    private final SearchService searchService;

    public EntryController(JournalProperties journalProperties, MonthFileNameResolver fileNameResolver,
            MonthFileParser parser, EntrySerializer serializer, SearchService searchService) {
        this.journalProperties = journalProperties;
        this.fileNameResolver = fileNameResolver;
        this.parser = parser;
        this.serializer = serializer;
        this.searchService = searchService;
    }

    @GetMapping("/api/health")
    public Map<String, Object> health() {
        Path baseDir = baseDir();
        return Map.of(
                "baseDir", baseDir.toString(),
                "exists", Files.exists(baseDir),
                "readable", Files.isReadable(baseDir));
    }

    @GetMapping("/api/years")
    public List<Integer> years() {
        try {
            return fileNameResolver.listYearDirectories(baseDir()).stream()
                    .map(p -> Integer.parseInt(p.getFileName().toString()))
                    .toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @GetMapping("/api/years/{year}/months")
    public List<Integer> months(@PathVariable int year) {
        Path yearDir = baseDir().resolve(String.valueOf(year));
        try {
            return fileNameResolver.resolveYearDirectory(yearDir).keySet().stream()
                    .map(YearMonth::getMonthValue)
                    .sorted()
                    .toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @GetMapping("/api/months/{year}/{month}")
    public List<EntrySummary> monthSummaries(@PathVariable int year, @PathVariable int month) {
        Path monthFile = monthFileFor(YearMonth.of(year, month));
        if (!Files.exists(monthFile)) {
            return List.of();
        }

        List<JournalEntry> entries;
        try {
            entries = parser.parseFile(monthFile);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }

        return entries.stream()
                .map(entry -> new EntrySummary(entry.date(), snippet(entry.body())))
                .toList();
    }

    @GetMapping("/api/entries/{date}")
    public ResponseEntity<JournalEntry> getEntry(@PathVariable LocalDate date) {
        Path monthFile = monthFileFor(date);

        if (!Files.exists(monthFile)) {
            return ResponseEntity.notFound().build();
        }

        List<JournalEntry> entries;
        try {
            entries = parser.parseFile(monthFile);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }

        return entries.stream()
                .filter(entry -> entry.date().equals(date))
                .findFirst()
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @GetMapping("/api/entries/{date}/adjacent")
    public AdjacentEntries adjacentEntries(@PathVariable LocalDate date) {
        try {
            return searchService.findAdjacent(baseDir(), date);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @PostMapping("/api/entries")
    public ResponseEntity<JournalEntry> createEntry(@RequestBody CreateEntryRequest request) {
        Path monthFile = monthFileFor(request.date());
        try {
            serializer.create(monthFile, request.date(), request.body());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(new JournalEntry(request.date(), request.body().strip(), false));
    }

    @PutMapping("/api/entries/{date}")
    public ResponseEntity<JournalEntry> updateEntry(@PathVariable LocalDate date,
            @RequestBody UpdateEntryRequest request) {
        Path monthFile = monthFileFor(date);
        try {
            serializer.update(monthFile, date, request.body());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return ResponseEntity.ok(new JournalEntry(date, request.body().strip(), false));
    }

    @GetMapping("/api/search")
    public List<SearchResult> search(@RequestParam String q) {
        try {
            return searchService.search(baseDir(), q);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @ExceptionHandler(EntryNotFoundException.class)
    public ResponseEntity<Void> handleNotFound() {
        return ResponseEntity.notFound().build();
    }

    @ExceptionHandler(EntryAlreadyExistsException.class)
    public ResponseEntity<Void> handleConflict() {
        return ResponseEntity.status(HttpStatus.CONFLICT).build();
    }

    private Path baseDir() {
        return Path.of(journalProperties.baseDir());
    }

    private Path monthFileFor(LocalDate date) {
        return monthFileFor(YearMonth.from(date));
    }

    /**
     * Resolves the file backing a given month. Prefers an existing file under the year
     * directory, whatever its historical naming convention — the archive spans decades of ad
     * hoc filenames (2-digit years, "Sept", full month names) that don't match the canonical
     * format this app writes going forward. Only falls back to constructing a canonical path
     * when no file exists yet for that month (e.g. creating the first entry in a new month).
     */
    private Path monthFileFor(YearMonth yearMonth) {
        Path yearDir = baseDir().resolve(String.valueOf(yearMonth.getYear()));
        Path existing;
        try {
            existing = fileNameResolver.resolveYearDirectory(yearDir).get(yearMonth);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return existing != null ? existing : yearDir.resolve(fileNameResolver.filenameFor(yearMonth));
    }

    private String snippet(String body) {
        String singleLine = body.replace("\n", " ").strip();
        int limit = 80;
        return singleLine.length() > limit ? singleLine.substring(0, limit) + "…" : singleLine;
    }

    public record CreateEntryRequest(LocalDate date, String body) {
    }

    public record UpdateEntryRequest(String body) {
    }
}
