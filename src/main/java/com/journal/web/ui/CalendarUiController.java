package com.journal.web.ui;

import com.journal.config.JournalProperties;
import com.journal.model.JournalEntry;
import com.journal.repository.MonthFileNameResolver;
import com.journal.repository.MonthFileParser;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.Month;
import java.time.YearMonth;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;

@Controller
public class CalendarUiController {

    private final JournalProperties journalProperties;
    private final MonthFileNameResolver fileNameResolver;
    private final MonthFileParser parser;

    public CalendarUiController(JournalProperties journalProperties, MonthFileNameResolver fileNameResolver,
            MonthFileParser parser) {
        this.journalProperties = journalProperties;
        this.fileNameResolver = fileNameResolver;
        this.parser = parser;
    }

    @GetMapping("/")
    public String home() {
        LocalDate today = LocalDate.now();
        return "redirect:/calendar/" + today.getYear() + "/" + today.getMonthValue();
    }

    @GetMapping("/calendar/{year}/{month}")
    public String calendar(@PathVariable int year, @PathVariable int month, Model model) {
        YearMonth yearMonth = YearMonth.of(year, month);
        Path monthFile = monthFileFor(yearMonth);

        Set<LocalDate> datesWithEntries = new HashSet<>();
        if (Files.exists(monthFile)) {
            try {
                for (JournalEntry entry : parser.parseFile(monthFile)) {
                    datesWithEntries.add(entry.date());
                }
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }

        LocalDate today = LocalDate.now();
        LocalDate firstOfMonth = yearMonth.atDay(1);
        int leadingBlanks = firstOfMonth.getDayOfWeek().getValue() % 7; // Sunday-first grid

        List<DayCell> cells = new ArrayList<>();
        for (int i = 0; i < leadingBlanks; i++) {
            cells.add(new DayCell(null, null, false, false));
        }
        for (int day = 1; day <= yearMonth.lengthOfMonth(); day++) {
            LocalDate date = yearMonth.atDay(day);
            cells.add(new DayCell(day, date.toString(), datesWithEntries.contains(date), date.equals(today)));
        }

        YearMonth previous = yearMonth.minusMonths(1);
        YearMonth next = yearMonth.plusMonths(1);

        model.addAttribute("year", year);
        model.addAttribute("month", month);
        model.addAttribute("monthName", Month.of(month).getDisplayName(TextStyle.FULL, Locale.ENGLISH));
        model.addAttribute("cells", cells);
        model.addAttribute("prevYear", previous.getYear());
        model.addAttribute("prevMonth", previous.getMonthValue());
        model.addAttribute("nextYear", next.getYear());
        model.addAttribute("nextMonth", next.getMonthValue());
        model.addAttribute("years", yearOptions(year));
        model.addAttribute("months", monthOptions());
        model.addAttribute("weekdays", List.of("Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat"));

        return "calendar";
    }

    private List<Integer> yearOptions(int currentlyViewedYear) {
        Set<Integer> years = new TreeSet<>();
        try {
            for (Path yearDir : fileNameResolver.listYearDirectories(baseDir())) {
                years.add(Integer.parseInt(yearDir.getFileName().toString()));
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        years.add(currentlyViewedYear);
        years.add(LocalDate.now().getYear());
        return new ArrayList<>(years);
    }

    private List<MonthOption> monthOptions() {
        List<MonthOption> options = new ArrayList<>();
        for (Month m : Month.values()) {
            options.add(new MonthOption(m.getValue(), m.getDisplayName(TextStyle.FULL, Locale.ENGLISH)));
        }
        return options;
    }

    private Path baseDir() {
        return Path.of(journalProperties.baseDir());
    }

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

    public record DayCell(Integer day, String date, boolean hasEntry, boolean isToday) {
    }

    public record MonthOption(int value, String name) {
    }
}
