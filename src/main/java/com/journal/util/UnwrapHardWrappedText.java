package com.journal.util;

import com.journal.repository.HeaderPattern;
import com.journal.repository.MonthFileNameResolver;
import com.journal.repository.TextFileReader;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * One-off maintenance utility: un-hard-wraps entry bodies. Some archive files were ported
 * from a word processor (e.g. WordPerfect) that hard-wrapped every line at a fixed column
 * width, so what was really one flowing paragraph became a literal newline every ~65-80
 * characters. This joins runs of consecutive non-blank lines within a paragraph back into
 * one line using spaces — but only when the preceding line's length falls within
 * [{@code minLineLength}, {@code maxLineLength}], a band around the real wrap column. Two
 * different kinds of line break must NOT be joined: a short intentional break (hitting Enter
 * for a new thought — usually well under the wrap column) and a long one (a modern, already
 * unwrapped paragraph sitting next to another with no blank line — usually well over it). A
 * genuine wrap-cut line clusters tightly just under the real margin width. Use {@code --stats}
 * first to see where that cluster actually is — scoped to a single file, a year, or the whole
 * archive — before picking bounds.
 *
 * <p>Never touches header lines, the blank line after a header, blank lines that separate
 * paragraphs within a body, or the blank-line separator between entries. Still a heuristic,
 * not a guarantee — review the dry-run counts before applying.
 */
public class UnwrapHardWrappedText {

    public static void main(String[] args) throws IOException {
        Args parsed = parseArgs(args);

        MonthFileNameResolver resolver = new MonthFileNameResolver();
        List<Path> files = resolveTargetFiles(resolver, parsed.baseDir(), parsed.maxYear());

        if (parsed.mode() == Mode.STATS) {
            printLengthHistogram(files);
            return;
        }
        if (parsed.mode() == Mode.RUN_STATS) {
            printRunLengthHistogram(files, parsed.minLineLength(), parsed.maxLineLength());
            return;
        }

        boolean apply = parsed.mode() == Mode.APPLY;
        if (apply) {
            Path baseDir = parsed.baseDir();
            Path backupDir = baseDir.resolveSibling(baseDir.getFileName() + "-backup-" + System.currentTimeMillis());
            copyDirectory(baseDir, backupDir);
            System.out.println("Backup created at: " + backupDir);
        }

        int totalFilesChanged = 0;
        int totalLineBreaksJoined = 0;

        for (Path file : files) {
            Result result = unwrapFile(file, parsed.minLineLength(), parsed.maxLineLength());
            if (result.joinedCount() > 0) {
                totalFilesChanged++;
                totalLineBreaksJoined += result.joinedCount();
                System.out.println(file.getParent().getFileName() + "/" + file.getFileName()
                        + ": " + result.joinedCount() + " line break(s) joined");
                if (apply) {
                    Files.writeString(file, result.newContent(), StandardCharsets.UTF_8);
                }
            }
        }

        System.out.println();
        System.out.println((apply ? "Applied. " : "Dry run (pass --apply to write). ")
                + "Files changed: " + totalFilesChanged
                + ", line breaks joined: " + totalLineBreaksJoined
                + ", line length band: [" + parsed.minLineLength() + ", " + parsed.maxLineLength() + "]");
    }

    record Args(Mode mode, Path baseDir, int minLineLength, int maxLineLength, int maxYear) {
    }

    /**
     * Positional args are {@code [path] [minLineLength] [maxLineLength] [maxYear]}. An empty
     * string in any slot is a valid placeholder meaning "use the default for this slot" — it
     * must still occupy the slot rather than being dropped, or every argument after it silently
     * shifts by one position (the exact bug this parsing used to have).
     */
    static Args parseArgs(String[] args) {
        Mode mode = Mode.DRY_RUN;
        List<String> positional = new ArrayList<>();
        for (String arg : args) {
            if (arg.equals("--apply")) {
                mode = Mode.APPLY;
            } else if (arg.equals("--stats")) {
                mode = Mode.STATS;
            } else if (arg.equals("--run-stats")) {
                mode = Mode.RUN_STATS;
            } else {
                positional.add(arg);
            }
        }
        String pathArg = !positional.isEmpty() ? positional.get(0) : "";
        Path baseDir = Path.of(!pathArg.isEmpty() ? pathArg : System.getProperty("user.home") + "/journal");
        int minLineLength = positional.size() > 1 && !positional.get(1).isEmpty() ? Integer.parseInt(positional.get(1)) : 0;
        int maxLineLength = positional.size() > 2 && !positional.get(2).isEmpty()
                ? Integer.parseInt(positional.get(2)) : Integer.MAX_VALUE;
        int maxYear = positional.size() > 3 && !positional.get(3).isEmpty()
                ? Integer.parseInt(positional.get(3)) : Integer.MAX_VALUE;
        return new Args(mode, baseDir, minLineLength, maxLineLength, maxYear);
    }

    enum Mode {
        DRY_RUN, APPLY, STATS, RUN_STATS
    }

    record Result(String newContent, int joinedCount) {
    }

    static Result unwrapFile(Path file) throws IOException {
        return unwrapFile(file, 0, Integer.MAX_VALUE);
    }

    static Result unwrapFile(Path file, int minLineLength, int maxLineLength) throws IOException {
        List<String> lines = TextFileReader.readString(file).lines().toList();
        List<Integer> headerIndexes = findConfirmedHeaderIndexes(lines);

        if (headerIndexes.isEmpty()) {
            return new Result(reassemble(lines), 0);
        }

        List<String> output = new ArrayList<>(lines.subList(0, headerIndexes.get(0)));
        int joined = 0;

        for (int i = 0; i < headerIndexes.size(); i++) {
            int headerIndex = headerIndexes.get(i);
            int entryEnd = (i + 1 < headerIndexes.size()) ? headerIndexes.get(i + 1) : lines.size();
            int bodyStart = Math.min(headerIndex + 2, entryEnd);

            // Header line + the blank line after it: untouched.
            output.addAll(lines.subList(headerIndex, bodyStart));

            List<String> bodySpan = lines.subList(bodyStart, entryEnd);

            // Trailing blank lines are the separator before the next header (or the file's
            // own trailing newline at EOF), not paragraph content — leave them exactly as-is.
            int contentEnd = bodySpan.size();
            while (contentEnd > 0 && bodySpan.get(contentEnd - 1).isBlank()) {
                contentEnd--;
            }

            ParagraphResult unwrapped = unwrapParagraphs(bodySpan.subList(0, contentEnd), minLineLength, maxLineLength);
            output.addAll(unwrapped.lines());
            joined += unwrapped.joinedCount();
            output.addAll(bodySpan.subList(contentEnd, bodySpan.size()));
        }

        return new Result(reassemble(output), joined);
    }

    private static final Pattern YEAR_DIR_NAME = Pattern.compile("\\d{4}");

    static List<Path> resolveTargetFiles(MonthFileNameResolver resolver, Path baseDir) throws IOException {
        return resolveTargetFiles(resolver, baseDir, Integer.MAX_VALUE);
    }

    /**
     * Accepts a path to scope the run: the archive root (e.g. {@code ~/journal}), a single
     * year directory (e.g. {@code ~/journal/1996}), or a single file (e.g.
     * {@code ~/journal/1996/Apr1996.txt}) — useful for narrowing in on one file's own length
     * distribution via {@code --stats} once a whole-archive band turns out to miss it.
     * {@code maxYear} additionally excludes any year directory after that year when scanning
     * an archive root or a single explicit year directory beyond it — useful once you've
     * confirmed recent years are false positives and want to scope a run to only the era where
     * the underlying format issue is actually plausible.
     */
    static List<Path> resolveTargetFiles(MonthFileNameResolver resolver, Path baseDir, int maxYear) throws IOException {
        if (Files.isRegularFile(baseDir)) {
            return List.of(baseDir);
        }

        List<Path> yearDirs = Files.isDirectory(baseDir) && YEAR_DIR_NAME.matcher(baseDir.getFileName().toString()).matches()
                ? List.of(baseDir)
                : resolver.listYearDirectories(baseDir);

        List<Path> files = new ArrayList<>();
        for (Path yearDir : yearDirs) {
            if (Integer.parseInt(yearDir.getFileName().toString()) > maxYear) {
                continue;
            }
            files.addAll(new TreeMap<>(resolver.resolveYearDirectory(yearDir)).values());
        }
        return files;
    }

    private static List<Integer> findConfirmedHeaderIndexes(List<String> lines) {
        List<Integer> headerIndexes = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            Matcher matcher = HeaderPattern.LINE.matcher(lines.get(i));
            if (matcher.matches() && EntryBoundaries.isConfirmedHeaderPosition(lines, i)) {
                headerIndexes.add(i);
            }
        }
        return headerIndexes;
    }

    private record ParagraphResult(List<String> lines, int joinedCount) {
    }

    /**
     * Blank lines pass through as paragraph breaks. Within a run of non-blank lines, keeps
     * joining the next line onto the current one with a space as long as the line most
     * recently appended falls within [{@code minLineLength}, {@code maxLineLength}] — a line
     * outside that band (too short or too long) ends the merge, since it likely wasn't cut off
     * by a margin.
     */
    private static ParagraphResult unwrapParagraphs(List<String> contentLines, int minLineLength, int maxLineLength) {
        List<String> result = new ArrayList<>();
        int joined = 0;
        int i = 0;
        while (i < contentLines.size()) {
            String line = contentLines.get(i);
            if (line.isBlank()) {
                result.add(line);
                i++;
                continue;
            }
            StringBuilder combined = new StringBuilder(line);
            String lastAppended = line;
            i++;
            while (i < contentLines.size() && !contentLines.get(i).isBlank()
                    && lastAppended.length() >= minLineLength && lastAppended.length() <= maxLineLength) {
                lastAppended = contentLines.get(i);
                combined.append(' ').append(lastAppended);
                joined++;
                i++;
            }
            result.add(combined.toString());
        }
        return new ParagraphResult(result, joined);
    }

    private static void printLengthHistogram(List<Path> files) throws IOException {
        List<Integer> lengths = new ArrayList<>();
        for (Path file : files) {
            collectJoinableLineLengths(file, lengths);
        }

        if (lengths.isEmpty()) {
            System.out.println("No joinable lines found.");
            return;
        }

        Collections.sort(lengths);
        int bucketSize = 5;
        Map<Integer, Integer> histogram = new TreeMap<>();
        for (int len : lengths) {
            histogram.merge((len / bucketSize) * bucketSize, 1, Integer::sum);
        }

        System.out.println("Length of every line currently considered joinable with the line after it:");
        int maxCount = histogram.values().stream().max(Integer::compareTo).orElse(1);
        for (Map.Entry<Integer, Integer> e : histogram.entrySet()) {
            int barLength = Math.max(1, (int) Math.round(50.0 * e.getValue() / maxCount));
            System.out.printf("%3d-%3d chars: %5d %s%n", e.getKey(), e.getKey() + bucketSize - 1, e.getValue(),
                    "#".repeat(barLength));
        }

        int count = lengths.size();
        double average = lengths.stream().mapToInt(Integer::intValue).average().orElse(0);
        int median = lengths.get(count / 2);
        System.out.println();
        System.out.printf("count=%d min=%d max=%d average=%.1f median=%d%n",
                count, lengths.get(0), lengths.get(count - 1), average, median);
    }

    private static void collectJoinableLineLengths(Path file, List<Integer> lengths) throws IOException {
        List<String> lines = TextFileReader.readString(file).lines().toList();
        List<Integer> headerIndexes = findConfirmedHeaderIndexes(lines);
        if (headerIndexes.isEmpty()) {
            return;
        }

        for (int i = 0; i < headerIndexes.size(); i++) {
            int headerIndex = headerIndexes.get(i);
            int entryEnd = (i + 1 < headerIndexes.size()) ? headerIndexes.get(i + 1) : lines.size();
            int bodyStart = Math.min(headerIndex + 2, entryEnd);
            List<String> bodySpan = lines.subList(bodyStart, entryEnd);

            int contentEnd = bodySpan.size();
            while (contentEnd > 0 && bodySpan.get(contentEnd - 1).isBlank()) {
                contentEnd--;
            }
            List<String> contentLines = bodySpan.subList(0, contentEnd);

            int j = 0;
            while (j < contentLines.size()) {
                if (contentLines.get(j).isBlank()) {
                    j++;
                    continue;
                }
                int paragraphStart = j;
                while (j < contentLines.size() && !contentLines.get(j).isBlank()) {
                    j++;
                }
                // Every line in this paragraph run except the last one is "joinable" with
                // whatever follows it.
                for (int k = paragraphStart; k < j - 1; k++) {
                    lengths.add(contentLines.get(k).length());
                }
            }
        }
    }

    /**
     * For a given band, shows how many original lines end up merged into each output line
     * (the "run length") — a stronger signal than raw line length for judging whether a merge
     * is a genuine multi-line wrapped paragraph (long runs) versus a coincidental two-line
     * false positive (isolated 2-line runs), especially in files where legitimate paragraph
     * breaks don't use a blank line and length alone can't fully disambiguate.
     */
    private static void printRunLengthHistogram(List<Path> files, int minLineLength, int maxLineLength) throws IOException {
        List<Integer> runLengths = new ArrayList<>();
        for (Path file : files) {
            collectRunLengths(file, minLineLength, maxLineLength, runLengths);
        }

        if (runLengths.isEmpty()) {
            System.out.println("No merge runs found for this band.");
            return;
        }

        Map<Integer, Integer> histogram = new TreeMap<>();
        for (int len : runLengths) {
            histogram.merge(len, 1, Integer::sum);
        }

        System.out.println("Original lines merged into each output line, for band ["
                + minLineLength + ", " + maxLineLength + "]:");
        int maxCount = histogram.values().stream().max(Integer::compareTo).orElse(1);
        for (Map.Entry<Integer, Integer> e : histogram.entrySet()) {
            int barLength = Math.max(1, (int) Math.round(50.0 * e.getValue() / maxCount));
            System.out.printf("%2d lines merged: %5d %s%n", e.getKey(), e.getValue(), "#".repeat(barLength));
        }

        int totalRuns = runLengths.size();
        long isolatedTwoLineRuns = runLengths.stream().filter(len -> len == 2).count();
        System.out.println();
        System.out.printf("total merge runs=%d, isolated 2-line runs=%d (%.0f%%)%n",
                totalRuns, isolatedTwoLineRuns, 100.0 * isolatedTwoLineRuns / totalRuns);
    }

    static void collectRunLengths(Path file, int minLineLength, int maxLineLength, List<Integer> runLengths)
            throws IOException {
        List<String> lines = TextFileReader.readString(file).lines().toList();
        List<Integer> headerIndexes = findConfirmedHeaderIndexes(lines);
        if (headerIndexes.isEmpty()) {
            return;
        }

        for (int i = 0; i < headerIndexes.size(); i++) {
            int headerIndex = headerIndexes.get(i);
            int entryEnd = (i + 1 < headerIndexes.size()) ? headerIndexes.get(i + 1) : lines.size();
            int bodyStart = Math.min(headerIndex + 2, entryEnd);
            List<String> bodySpan = lines.subList(bodyStart, entryEnd);

            int contentEnd = bodySpan.size();
            while (contentEnd > 0 && bodySpan.get(contentEnd - 1).isBlank()) {
                contentEnd--;
            }
            List<String> contentLines = bodySpan.subList(0, contentEnd);

            int j = 0;
            while (j < contentLines.size()) {
                String line = contentLines.get(j);
                if (line.isBlank()) {
                    j++;
                    continue;
                }
                int runLength = 1;
                String lastAppended = line;
                j++;
                while (j < contentLines.size() && !contentLines.get(j).isBlank()
                        && lastAppended.length() >= minLineLength && lastAppended.length() <= maxLineLength) {
                    lastAppended = contentLines.get(j);
                    runLength++;
                    j++;
                }
                if (runLength > 1) {
                    runLengths.add(runLength);
                }
            }
        }
    }

    private static String reassemble(List<String> lines) {
        return lines.isEmpty() ? "" : String.join("\n", lines) + "\n";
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
