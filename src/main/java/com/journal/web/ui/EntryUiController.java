package com.journal.web.ui;

import com.journal.config.JournalProperties;
import com.journal.model.AdjacentEntries;
import com.journal.model.JournalEntry;
import com.journal.repository.EntryAlreadyExistsException;
import com.journal.repository.EntryNotFoundException;
import com.journal.repository.EntrySerializer;
import com.journal.repository.MonthFileNameResolver;
import com.journal.repository.MonthFileParser;
import com.journal.repository.SearchService;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

@Controller
public class EntryUiController {

    private static final DateTimeFormatter DISPLAY_DATE_FORMAT =
            DateTimeFormatter.ofPattern("EEEE, MMMM d, yyyy", Locale.ENGLISH);
    private static final DateTimeFormatter NAV_DATE_FORMAT =
            DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.ENGLISH);

    private final JournalProperties journalProperties;
    private final MonthFileNameResolver fileNameResolver;
    private final MonthFileParser parser;
    private final EntrySerializer serializer;
    private final SearchService searchService;

    public EntryUiController(JournalProperties journalProperties, MonthFileNameResolver fileNameResolver,
            MonthFileParser parser, EntrySerializer serializer, SearchService searchService) {
        this.journalProperties = journalProperties;
        this.fileNameResolver = fileNameResolver;
        this.parser = parser;
        this.serializer = serializer;
        this.searchService = searchService;
    }

    @GetMapping("/entry/{date}")
    public String viewEntry(@PathVariable LocalDate date, Model model) {
        boolean saved = model.containsAttribute("saved");
        populateModel(date, model);
        model.addAttribute("saved", saved);
        return "entry";
    }

    @PostMapping("/entry/{date}")
    public String saveEntry(@PathVariable LocalDate date, @RequestParam String body,
            Model model, RedirectAttributes redirectAttributes) {
        if (body.isBlank()) {
            populateModel(date, model);
            model.addAttribute("body", body);
            model.addAttribute("error", "Entry text can't be empty.");
            return "entry";
        }

        Path monthFile = monthFileFor(date);
        try {
            if (findEntry(monthFile, date).isPresent()) {
                serializer.update(monthFile, date, body);
            } else {
                serializer.create(monthFile, date, body);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (EntryNotFoundException | EntryAlreadyExistsException e) {
            populateModel(date, model);
            model.addAttribute("body", body);
            model.addAttribute("error", "Could not save this entry.");
            return "entry";
        }

        redirectAttributes.addFlashAttribute("saved", true);
        return "redirect:/entry/" + date;
    }

    private void populateModel(LocalDate date, Model model) {
        Path monthFile = monthFileFor(date);
        Optional<JournalEntry> entry = findEntry(monthFile, date);

        AdjacentEntries adjacent;
        try {
            adjacent = searchService.findAdjacent(baseDir(), date);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }

        model.addAttribute("date", date);
        model.addAttribute("displayDate", DISPLAY_DATE_FORMAT.format(date));
        model.addAttribute("body", entry.map(JournalEntry::body).orElse(""));
        model.addAttribute("exists", entry.isPresent());
        model.addAttribute("previousDate", adjacent.previous());
        model.addAttribute("nextDate", adjacent.next());
        model.addAttribute("previousDateDisplay",
                adjacent.previous() != null ? NAV_DATE_FORMAT.format(adjacent.previous()) : null);
        model.addAttribute("nextDateDisplay",
                adjacent.next() != null ? NAV_DATE_FORMAT.format(adjacent.next()) : null);
        model.addAttribute("calendarYear", date.getYear());
        model.addAttribute("calendarMonth", date.getMonthValue());
    }

    private Optional<JournalEntry> findEntry(Path monthFile, LocalDate date) {
        if (!Files.exists(monthFile)) {
            return Optional.empty();
        }
        List<JournalEntry> entries;
        try {
            entries = parser.parseFile(monthFile);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return entries.stream().filter(e -> e.date().equals(date)).findFirst();
    }

    private Path baseDir() {
        return Path.of(journalProperties.baseDir());
    }

    private Path monthFileFor(LocalDate date) {
        YearMonth yearMonth = YearMonth.from(date);
        Path yearDir = baseDir().resolve(String.valueOf(yearMonth.getYear()));
        Path existing;
        try {
            existing = fileNameResolver.resolveYearDirectory(yearDir).get(yearMonth);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return existing != null ? existing : yearDir.resolve(fileNameResolver.filenameFor(yearMonth));
    }
}
