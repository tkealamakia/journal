package com.journal.repository;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Month;
import java.time.YearMonth;
import java.time.format.TextStyle;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

@Component
public class MonthFileNameResolver {

    private static final Logger log = LoggerFactory.getLogger(MonthFileNameResolver.class);

    /**
     * A leading alphabetic month token, then a 4-digit year, then ".txt". Used for filenames
     * that carry their own unambiguous year. Real archives also contain 2-digit-year filenames
     * (e.g. "dec92.txt") which are ambiguous in isolation — see {@link #resolveYearDirectory}.
     */
    private static final Pattern FOUR_DIGIT_YEAR_FILENAME =
            Pattern.compile("^([A-Za-z]+)(\\d{4})\\.txt$", Pattern.CASE_INSENSITIVE);

    /** Same as above but accepts a 2- or 4-digit year; the digits themselves are not used. */
    private static final Pattern DATED_FILENAME =
            Pattern.compile("^([A-Za-z]+)(?:\\d{2}|\\d{4})\\.txt$", Pattern.CASE_INSENSITIVE);

    private static final Pattern YEAR_DIR = Pattern.compile("\\d{4}");

    private static final Map<String, Month> MONTH_ALIASES = buildMonthAliases();

    public Optional<YearMonth> parseFilename(String filename) {
        Matcher matcher = FOUR_DIGIT_YEAR_FILENAME.matcher(filename);
        if (!matcher.matches()) {
            return Optional.empty();
        }
        return monthFromToken(matcher.group(1)).map(month -> YearMonth.of(Integer.parseInt(matcher.group(2)), month));
    }

    public String filenameFor(YearMonth yearMonth) {
        String abbreviation = yearMonth.getMonth().getDisplayName(TextStyle.SHORT, Locale.ENGLISH);
        return abbreviation + yearMonth.getYear() + ".txt";
    }

    /**
     * Resolves every recognizable dated file in a year directory. The directory's own name is
     * treated as the authoritative year — real archives use inconsistent 2-digit years within
     * the filename itself (e.g. "dec92.txt" under a "1992" directory), so only the month is
     * read out of the filename rather than trusting embedded year digits.
     */
    public Map<YearMonth, Path> resolveYearDirectory(Path yearDir) throws IOException {
        if (!Files.isDirectory(yearDir)) {
            return Map.of();
        }
        Matcher yearMatcher = YEAR_DIR.matcher(yearDir.getFileName().toString());
        if (!yearMatcher.matches()) {
            return Map.of();
        }
        int year = Integer.parseInt(yearMatcher.group());

        List<Path> files;
        try (Stream<Path> stream = Files.list(yearDir)) {
            files = stream.filter(Files::isRegularFile).toList();
        }

        Map<YearMonth, Path> result = new HashMap<>();
        for (Path file : files) {
            Optional<Month> month = monthFromFilename(file.getFileName().toString());
            if (month.isPresent()) {
                result.put(YearMonth.of(year, month.get()), file);
            } else {
                log.debug("Ignoring unrecognized file in journal directory: {}", file);
            }
        }
        return result;
    }

    /**
     * Immediate subdirectories of {@code baseDir} whose name is a 4-digit year, sorted.
     * Used to scope directory scans (search, year listing) to the archive shape and
     * away from unrelated files that might otherwise live alongside it.
     */
    public List<Path> listYearDirectories(Path baseDir) throws IOException {
        if (!Files.isDirectory(baseDir)) {
            return List.of();
        }
        try (Stream<Path> entries = Files.list(baseDir)) {
            return entries.filter(Files::isDirectory)
                    .filter(p -> YEAR_DIR.matcher(p.getFileName().toString()).matches())
                    .sorted()
                    .toList();
        }
    }

    private Optional<Month> monthFromFilename(String filename) {
        Matcher matcher = DATED_FILENAME.matcher(filename);
        if (!matcher.matches()) {
            return Optional.empty();
        }
        return monthFromToken(matcher.group(1));
    }

    private Optional<Month> monthFromToken(String token) {
        return Optional.ofNullable(MONTH_ALIASES.get(token.toLowerCase(Locale.ROOT)));
    }

    private static Map<String, Month> buildMonthAliases() {
        Map<String, Month> aliases = new HashMap<>();
        for (Month month : Month.values()) {
            aliases.put(month.getDisplayName(TextStyle.SHORT, Locale.ENGLISH).toLowerCase(Locale.ROOT), month);
            aliases.put(month.getDisplayName(TextStyle.FULL, Locale.ENGLISH).toLowerCase(Locale.ROOT), month);
        }
        aliases.put("sept", Month.SEPTEMBER); // common irregular abbreviation, e.g. "Sept2005.txt"
        return aliases;
    }
}
