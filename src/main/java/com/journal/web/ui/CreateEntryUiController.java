package com.journal.web.ui;

import com.journal.config.JournalProperties;
import com.journal.repository.EntryAlreadyExistsException;
import com.journal.repository.EntrySerializer;
import com.journal.repository.MonthFileNameResolver;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;

@Controller
public class CreateEntryUiController {

    private final JournalProperties journalProperties;
    private final MonthFileNameResolver fileNameResolver;
    private final EntrySerializer serializer;

    public CreateEntryUiController(JournalProperties journalProperties, MonthFileNameResolver fileNameResolver,
            EntrySerializer serializer) {
        this.journalProperties = journalProperties;
        this.fileNameResolver = fileNameResolver;
        this.serializer = serializer;
    }

    @GetMapping("/entry/new")
    public String newEntryForm(@RequestParam(required = false) String date, Model model) {
        model.addAttribute("initialDate", date != null ? date : LocalDate.now().toString());
        return "entry-new";
    }

    @PostMapping("/entry/new")
    public String createEntry(@RequestParam String date, @RequestParam String body, Model model,
            RedirectAttributes redirectAttributes) {
        LocalDate parsedDate;
        try {
            parsedDate = LocalDate.parse(date);
        } catch (DateTimeParseException e) {
            model.addAttribute("initialDate", date);
            model.addAttribute("body", body);
            model.addAttribute("error", "Please choose a valid date.");
            return "entry-new";
        }

        if (body.isBlank()) {
            model.addAttribute("initialDate", date);
            model.addAttribute("body", body);
            model.addAttribute("error", "Entry text can't be empty.");
            return "entry-new";
        }

        Path monthFile = monthFileFor(parsedDate);
        try {
            serializer.create(monthFile, parsedDate, body);
        } catch (EntryAlreadyExistsException e) {
            model.addAttribute("initialDate", date);
            model.addAttribute("body", body);
            model.addAttribute("error", "An entry for that date already exists.");
            return "entry-new";
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }

        redirectAttributes.addFlashAttribute("saved", true);
        return "redirect:/entry/" + parsedDate;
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
