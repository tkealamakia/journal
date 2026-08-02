package com.journal.util;

import com.journal.repository.HeaderPattern;
import com.journal.repository.MonthFileNameResolver;
import com.journal.repository.TextFileReader;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.stream.Stream;

/**
 * One-off maintenance utility: rewrites every structurally-confirmed date header in the
 * archive to the canonical "Weekday, Month Day, Year" format, computing the weekday fresh
 * from the parsed date. Never touches anything other than confirmed header lines.
 */
public class NormalizeHeaders {

    private static final DateTimeFormatter CANONICAL =
            DateTimeFormatter.ofPattern("EEEE, MMMM d, yyyy", Locale.ENGLISH);

    public static void main(String[] args) throws IOException {
        boolean apply = args.length > 0 && args[0].equals("--apply");
        Path baseDir = Path.of(args.length > 1 ? args[1] : System.getProperty("user.home") + "/journal");
        MonthFileNameResolver resolver = new MonthFileNameResolver();

        if (apply) {
            Path backupDir = baseDir.resolveSibling(baseDir.getFileName() + "-backup-" + System.currentTimeMillis());
            copyDirectory(baseDir, backupDir);
            System.out.println("Backup created at: " + backupDir);
        }

        List<Path> yearDirs = resolver.listYearDirectories(baseDir);
        int totalFilesChanged = 0;
        int totalHeadersNormalized = 0;

        for (Path yearDir : yearDirs) {
            Map<YearMonth, Path> files = new TreeMap<>(resolver.resolveYearDirectory(yearDir));
            for (Path file : files.values()) {
                Result result = normalizeFile(file);
                if (result.changedCount() > 0) {
                    totalFilesChanged++;
                    totalHeadersNormalized += result.changedCount();
                    System.out.println(yearDir.getFileName() + "/" + file.getFileName()
                            + ": " + result.changedCount() + " header(s) normalized");
                    if (apply) {
                        Files.writeString(file, result.newContent(), StandardCharsets.UTF_8);
                    }
                }
            }
        }

        System.out.println();
        System.out.println((apply ? "Applied. " : "Dry run (pass --apply to write). ")
                + "Files changed: " + totalFilesChanged
                + ", headers normalized: " + totalHeadersNormalized);
    }

    private record Result(String newContent, int changedCount) {
    }

    static Result normalizeFile(Path file) throws IOException {
        List<String> lines = TextFileReader.readString(file).lines().toList();
        List<String> output = new ArrayList<>(lines);
        int changed = 0;

        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i);
            Matcher matcher = HeaderPattern.LINE.matcher(line);
            if (!matcher.matches() || !EntryBoundaries.isConfirmedHeaderPosition(lines, i)) {
                continue;
            }
            LocalDate date = HeaderPattern.parse(matcher).date();
            String canonical = CANONICAL.format(date);
            if (!canonical.equals(line)) {
                output.set(i, canonical);
                changed++;
            }
        }

        String newContent = lines.isEmpty() ? "" : String.join("\n", output) + "\n";
        return new Result(newContent, changed);
    }

    private static void copyDirectory(Path source, Path target) throws IOException {
        try (Stream<Path> stream = Files.walk(source)) {
            for (Path path : (Iterable<Path>) stream::iterator) {
                Path dest = target.resolve(source.relativize(path));
                if (Files.isDirectory(path)) {
                    Files.createDirectories(dest);
                } else {
                    Files.copy(path, dest, StandardCopyOption.COPY_ATTRIBUTES);
                }
            }
        }
    }
}
