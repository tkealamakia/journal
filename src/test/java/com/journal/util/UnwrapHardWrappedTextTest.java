package com.journal.util;

import com.journal.repository.MonthFileNameResolver;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class UnwrapHardWrappedTextTest {

    @Test
    void parseArgsTreatsAnEmptyPathPlaceholderAsDefaultRatherThanShiftingLaterArgs() {
        // Regression test: an empty string in the path slot ("" meaning "use the default
        // path") used to get silently dropped entirely, shifting minLineLength/maxLineLength
        // each one position earlier and silently corrupting the run.
        var args = UnwrapHardWrappedText.parseArgs(new String[] {"", "55", "95"});

        assertThat(args.baseDir()).isEqualTo(Path.of(System.getProperty("user.home"), "journal"));
        assertThat(args.minLineLength()).isEqualTo(55);
        assertThat(args.maxLineLength()).isEqualTo(95);
    }

    @Test
    void parseArgsHandlesAnExplicitPathWithNoLengthBounds() {
        var args = UnwrapHardWrappedText.parseArgs(new String[] {"/tmp/some-archive"});

        assertThat(args.baseDir()).isEqualTo(Path.of("/tmp/some-archive"));
        assertThat(args.minLineLength()).isEqualTo(0);
        assertThat(args.maxLineLength()).isEqualTo(Integer.MAX_VALUE);
    }

    @Test
    void parseArgsRecognizesApplyAndStatsFlagsRegardlessOfPosition() {
        var applyArgs = UnwrapHardWrappedText.parseArgs(new String[] {"--apply", "", "55", "95"});
        assertThat(applyArgs.mode()).isEqualTo(UnwrapHardWrappedText.Mode.APPLY);
        assertThat(applyArgs.minLineLength()).isEqualTo(55);
        assertThat(applyArgs.maxLineLength()).isEqualTo(95);

        var statsArgs = UnwrapHardWrappedText.parseArgs(new String[] {"--stats"});
        assertThat(statsArgs.mode()).isEqualTo(UnwrapHardWrappedText.Mode.STATS);

        var dryRunArgs = UnwrapHardWrappedText.parseArgs(new String[] {});
        assertThat(dryRunArgs.mode()).isEqualTo(UnwrapHardWrappedText.Mode.DRY_RUN);

        var runStatsArgs = UnwrapHardWrappedText.parseArgs(new String[] {"--run-stats"});
        assertThat(runStatsArgs.mode()).isEqualTo(UnwrapHardWrappedText.Mode.RUN_STATS);
    }

    @Test
    void collectRunLengthsDistinguishesLongGenuineWrapsFromIsolatedTwoLineMerges(@TempDir Path dir) throws IOException {
        Path file = dir.resolve("Jan1993.txt");
        Files.writeString(file,
                // A genuine 5-line wrapped paragraph (no blank lines between them).
                "January 2, 1993\n\n"
                        + "Line one of a long wrapped paragraph that\n"
                        + "keeps going and going across several\n"
                        + "physical lines because the old editor kept\n"
                        + "auto-wrapping every single line right at\n"
                        + "the margin, all the way to the end.\n"
                        + "\n"
                        // An isolated two-line "paragraph" (no blank line before it either) —
                        // could be a real short wrap OR two unrelated short paragraphs.
                        + "This line happens to be long enough for the band\n"
                        + "and this one finishes the thought.\n");

        List<Integer> runLengths = new ArrayList<>();
        UnwrapHardWrappedText.collectRunLengths(file, 30, 90, runLengths);

        assertThat(runLengths).containsExactlyInAnyOrder(5, 2);
    }

    @Test
    void parseArgsReadsAnOptionalMaxYearInTheFourthSlot() {
        var withMaxYear = UnwrapHardWrappedText.parseArgs(new String[] {"", "55", "95", "2010"});
        assertThat(withMaxYear.maxYear()).isEqualTo(2010);

        var withoutMaxYear = UnwrapHardWrappedText.parseArgs(new String[] {"", "55", "95"});
        assertThat(withoutMaxYear.maxYear()).isEqualTo(Integer.MAX_VALUE);
    }

    @Test
    void resolveTargetFilesExcludesYearDirectoriesAfterMaxYear(@TempDir Path tempDir) throws IOException {
        MonthFileNameResolver resolver = new MonthFileNameResolver();

        Path archiveRoot = Files.createDirectory(tempDir.resolve("archive"));
        Path year1996 = Files.createDirectory(archiveRoot.resolve("1996"));
        Path year2026 = Files.createDirectory(archiveRoot.resolve("2026"));
        Path mar1996 = Files.writeString(year1996.resolve("Mar1996.txt"), "March 1, 1996\n\nEntry.\n");
        Files.writeString(year2026.resolve("Mar2026.txt"), "March 1, 2026\n\nEntry.\n");

        assertThat(UnwrapHardWrappedText.resolveTargetFiles(resolver, archiveRoot, 2010))
                .containsExactly(mar1996);
    }

    @Test
    void resolveTargetFilesAcceptsAnArchiveRootAYearDirectoryOrASingleFile(@TempDir Path tempDir) throws IOException {
        MonthFileNameResolver resolver = new MonthFileNameResolver();

        Path archiveRoot = Files.createDirectory(tempDir.resolve("archive"));
        Path year1996 = Files.createDirectory(archiveRoot.resolve("1996"));
        Path year1997 = Files.createDirectory(archiveRoot.resolve("1997"));
        Path mar1996 = Files.writeString(year1996.resolve("Mar1996.txt"), "March 1, 1996\n\nEntry.\n");
        Path apr1996 = Files.writeString(year1996.resolve("Apr1996.txt"), "April 1, 1996\n\nEntry.\n");
        Path jan1997 = Files.writeString(year1997.resolve("Jan1997.txt"), "January 1, 1997\n\nEntry.\n");

        // Archive root: every file across every year.
        assertThat(UnwrapHardWrappedText.resolveTargetFiles(resolver, archiveRoot))
                .containsExactlyInAnyOrder(mar1996, apr1996, jan1997);

        // A single year directory passed directly (the bug this regression-tests: it has no
        // year-shaped subdirectories of its own, so it must be recognized as the target itself
        // rather than silently yielding zero files).
        assertThat(UnwrapHardWrappedText.resolveTargetFiles(resolver, year1996))
                .containsExactlyInAnyOrder(mar1996, apr1996);

        // A single file, for narrowing in on one month's own length distribution.
        assertThat(UnwrapHardWrappedText.resolveTargetFiles(resolver, apr1996))
                .containsExactly(apr1996);
    }

    @Test
    void joinsAWrappedParagraphIntoOneLine(@TempDir Path dir) throws IOException {
        Path file = dir.resolve("Jan1993.txt");
        Files.writeString(file,
                "Sunday, January 2, 1993\n\n"
                        + "This is a sentence that got\n"
                        + "hard-wrapped at some fixed\n"
                        + "column width by an old editor.\n");

        var result = UnwrapHardWrappedText.unwrapFile(file);

        assertThat(result.joinedCount()).isEqualTo(2);
        assertThat(result.newContent()).isEqualTo(
                "Sunday, January 2, 1993\n\n"
                        + "This is a sentence that got hard-wrapped at some fixed column width by an old editor.\n");
    }

    @Test
    void preservesRealInternalParagraphBreaksWithinABody(@TempDir Path dir) throws IOException {
        Path file = dir.resolve("Jan1993.txt");
        Files.writeString(file,
                "Sunday, January 2, 1993\n\n"
                        + "First wrapped\nparagraph here.\n"
                        + "\n"
                        + "Second wrapped\nparagraph here too.\n");

        var result = UnwrapHardWrappedText.unwrapFile(file);

        assertThat(result.joinedCount()).isEqualTo(2);
        assertThat(result.newContent()).isEqualTo(
                "Sunday, January 2, 1993\n\n"
                        + "First wrapped paragraph here.\n"
                        + "\n"
                        + "Second wrapped paragraph here too.\n");
    }

    @Test
    void leavesAlreadyUnwrappedEntriesCompletelyUntouched(@TempDir Path dir) throws IOException {
        Path file = dir.resolve("Jul2026.txt");
        String original = "Sunday, July 26, 2026\n\nHere is what a normal entry looks like\n";
        Files.writeString(file, original);

        var result = UnwrapHardWrappedText.unwrapFile(file);

        assertThat(result.joinedCount()).isZero();
        assertThat(result.newContent()).isEqualTo(original);
    }

    @Test
    void neverTouchesTheHeaderLineOrTheBlankLineAfterIt(@TempDir Path dir) throws IOException {
        Path file = dir.resolve("Jan1993.txt");
        Files.writeString(file,
                "January 2, 1993\n\n"
                        + "Wrapped line one\nwrapped line two.\n");

        var result = UnwrapHardWrappedText.unwrapFile(file);

        assertThat(result.newContent()).startsWith("January 2, 1993\n\n");
    }

    @Test
    void preservesTheExactSeparatorBetweenEntriesRegardlessOfBlankLineCount(@TempDir Path dir) throws IOException {
        // Two-blank-line convention (modern era).
        Path twoBlankFile = dir.resolve("two-blank.txt");
        Files.writeString(twoBlankFile,
                "Sunday, July 26, 2026\n\nWrapped one\nline body.\n\n\n"
                        + "Monday, July 27, 2026\n\nSecond entry.\n");

        var twoBlankResult = UnwrapHardWrappedText.unwrapFile(twoBlankFile);
        assertThat(twoBlankResult.newContent()).contains("Wrapped one line body.\n\n\nMonday");

        // Single-blank-line convention (older era): date, blank, entry, blank, date...
        Path oneBlankFile = dir.resolve("one-blank.txt");
        Files.writeString(oneBlankFile,
                "January 2, 1993\n\nWrapped one\nline body.\n\n"
                        + "January 15, 1993\n\nSecond entry.\n");

        var oneBlankResult = UnwrapHardWrappedText.unwrapFile(oneBlankFile);
        assertThat(oneBlankResult.newContent()).contains("Wrapped one line body.\n\nJanuary 15, 1993");
    }

    @Test
    void handlesMultipleEntriesIndependentlyInTheSameFile(@TempDir Path dir) throws IOException {
        Path file = dir.resolve("Jan1993.txt");
        Files.writeString(file,
                "January 2, 1993\n\nWrapped first\nentry body.\n\n"
                        + "January 15, 1993\n\nAlready fine.\n");

        var result = UnwrapHardWrappedText.unwrapFile(file);

        assertThat(result.joinedCount()).isEqualTo(1);
        assertThat(result.newContent()).isEqualTo(
                "January 2, 1993\n\nWrapped first entry body.\n\n"
                        + "January 15, 1993\n\nAlready fine.\n");
    }

    @Test
    void fileWithNoConfirmedHeadersIsReturnedCompletelyUnchanged(@TempDir Path dir) throws IOException {
        Path file = dir.resolve("notes.txt");
        String original = "Just some stray text.\nNo entry headers here.\n";
        Files.writeString(file, original);

        var result = UnwrapHardWrappedText.unwrapFile(file);

        assertThat(result.joinedCount()).isZero();
        assertThat(result.newContent()).isEqualTo(original);
    }

    @Test
    void doesNotJoinADateShapedLineEmbeddedInAParagraph(@TempDir Path dir) throws IOException {
        // A date-shaped line with prose directly before and after it (no blank lines) is not
        // a confirmed header and must not be treated as a boundary — the whole paragraph,
        // including that line, should just get unwrapped as ordinary wrapped text.
        Path file = dir.resolve("Jan1993.txt");
        Files.writeString(file,
                "January 2, 1993\n\n"
                        + "I was thinking about that day.\n"
                        + "March 15, 1993\n"
                        + "It wasn't actually a new entry.\n");

        var result = UnwrapHardWrappedText.unwrapFile(file);

        assertThat(result.newContent()).isEqualTo(
                "January 2, 1993\n\n"
                        + "I was thinking about that day. March 15, 1993 It wasn't actually a new entry.\n");
    }

    @Test
    void aShortLineBelowTheBandIsNotMergedWithWhatFollows(@TempDir Path dir) throws IOException {
        // Simulates hitting Enter to intentionally start a new paragraph/thought: the finished
        // line is short (not cut off by a margin), so with a length band it should stay its
        // own line instead of getting merged into what comes after it.
        Path file = dir.resolve("Jan1993.txt");
        Files.writeString(file,
                "January 2, 1993\n\n"
                        + "Short line.\n"
                        + "This starts a new thought entirely.\n");

        var result = UnwrapHardWrappedText.unwrapFile(file, 40, 100);

        assertThat(result.joinedCount()).isZero();
        assertThat(result.newContent()).isEqualTo(
                "January 2, 1993\n\nShort line.\nThis starts a new thought entirely.\n");
    }

    @Test
    void aLineWithinTheBandStillGetsMergedWithWhatFollows(@TempDir Path dir) throws IOException {
        Path file = dir.resolve("Jan1993.txt");
        String wrappedLine = "This line is long enough to look like a wrapped line"; // 54 chars
        assertThat(wrappedLine.length()).isBetween(40, 100);
        Files.writeString(file,
                "January 2, 1993\n\n"
                        + wrappedLine + "\n"
                        + "and this is its continuation.\n");

        var result = UnwrapHardWrappedText.unwrapFile(file, 40, 100);

        assertThat(result.joinedCount()).isEqualTo(1);
        assertThat(result.newContent()).isEqualTo(
                "January 2, 1993\n\n" + wrappedLine + " and this is its continuation.\n");
    }

    @Test
    void aLineAboveTheBandIsNotMergedWithWhatFollows(@TempDir Path dir) throws IOException {
        // Simulates a modern, already-unwrapped (naturally long) paragraph sitting next to
        // another paragraph with no blank line between them — not a wrap artifact, so it
        // should stay separate even though it's non-blank-adjacent to the next line.
        Path file = dir.resolve("Jan1993.txt");
        String longModernLine = "x".repeat(150);
        assertThat(longModernLine.length()).isGreaterThan(100);
        Files.writeString(file,
                "January 2, 1993\n\n"
                        + longModernLine + "\n"
                        + "A separate new thought.\n");

        var result = UnwrapHardWrappedText.unwrapFile(file, 40, 100);

        assertThat(result.joinedCount()).isZero();
        assertThat(result.newContent()).isEqualTo(
                "January 2, 1993\n\n" + longModernLine + "\nA separate new thought.\n");
    }

    @Test
    void applyingIsIdempotent(@TempDir Path dir) throws IOException {
        Path file = dir.resolve("Jan1993.txt");
        Files.writeString(file,
                "January 2, 1993\n\nWrapped first\nentry body.\n\n"
                        + "January 15, 1993\n\nAlready fine.\n");

        var first = UnwrapHardWrappedText.unwrapFile(file);
        Files.writeString(file, first.newContent());

        var second = UnwrapHardWrappedText.unwrapFile(file);

        assertThat(second.joinedCount()).isZero();
        assertThat(second.newContent()).isEqualTo(first.newContent());
    }
}
