package com.journal.repository;

import com.journal.model.JournalEntry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Path;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;

@Component
public class MonthFileParser {

    private static final Logger log = LoggerFactory.getLogger(MonthFileParser.class);

    public List<JournalEntry> parseFile(Path file) throws IOException {
        return parse(TextFileReader.readString(file).lines().toList());
    }

    public List<JournalEntry> parse(List<String> lines) {
        List<Integer> headerIndexes = new ArrayList<>();
        List<Matcher> headerMatches = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            Matcher matcher = HeaderPattern.LINE.matcher(lines.get(i));
            if (matcher.matches()) {
                headerIndexes.add(i);
                headerMatches.add(matcher);
            }
        }

        if (headerIndexes.isEmpty()) {
            log.warn("No entry headers found while parsing month file ({} lines)", lines.size());
            return List.of();
        }

        List<JournalEntry> entries = new ArrayList<>();
        for (int i = 0; i < headerIndexes.size(); i++) {
            Matcher matcher = headerMatches.get(i);
            int bodyStart = headerIndexes.get(i) + 2; // skip header line + the blank line after it
            int bodyEnd = (i + 1 < headerIndexes.size()) ? headerIndexes.get(i + 1) : lines.size();

            List<String> bodyLines = bodyStart < bodyEnd
                    ? lines.subList(bodyStart, bodyEnd)
                    : List.of();
            String body = rightTrimBlankLines(bodyLines);

            HeaderPattern.Parsed parsed = HeaderPattern.parse(matcher);
            LocalDate date = parsed.date();

            boolean weekdayMismatch = parsed.statedWeekday() != null && parsed.statedWeekday() != date.getDayOfWeek();
            if (weekdayMismatch) {
                log.warn("Header weekday {} does not match actual weekday {} for date {}",
                        parsed.statedWeekday(), date.getDayOfWeek(), date);
            }

            entries.add(new JournalEntry(date, body, weekdayMismatch));
        }

        return entries;
    }

    private String rightTrimBlankLines(List<String> bodyLines) {
        int end = bodyLines.size();
        while (end > 0 && bodyLines.get(end - 1).isBlank()) {
            end--;
        }
        return String.join("\n", bodyLines.subList(0, end));
    }
}
