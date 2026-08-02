package com.journal.repository;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Month;
import java.time.YearMonth;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

class MonthFileNameResolverTest {

    private final MonthFileNameResolver resolver = new MonthFileNameResolver();

    @Test
    void abbreviatedFilenameResolvesToCorrectYearMonth() {
        Optional<YearMonth> yearMonth = resolver.parseFilename("Jul2026.txt");

        assertThat(yearMonth).contains(YearMonth.of(2026, Month.JULY));
    }

    @Test
    void januaryAbbreviationResolvesCorrectly() {
        Optional<YearMonth> yearMonth = resolver.parseFilename("Jan2005.txt");

        assertThat(yearMonth).contains(YearMonth.of(2005, Month.JANUARY));
    }

    @Test
    void fullMonthNameResolvesCorrectly() {
        // The real archive has decades of ad hoc naming, including full month names.
        assertThat(resolver.parseFilename("July2026.txt")).contains(YearMonth.of(2026, Month.JULY));
        assertThat(resolver.parseFilename("December2019.txt")).contains(YearMonth.of(2019, Month.DECEMBER));
    }

    @Test
    void irregularSeptAbbreviationResolvesCorrectly() {
        assertThat(resolver.parseFilename("Sept2005.txt")).contains(YearMonth.of(2005, Month.SEPTEMBER));
    }

    @Test
    void filenameMatchingIsCaseInsensitive() {
        assertThat(resolver.parseFilename("dec2026.txt")).contains(YearMonth.of(2026, Month.DECEMBER));
        assertThat(resolver.parseFilename("DEC2026.txt")).contains(YearMonth.of(2026, Month.DECEMBER));
    }

    @Test
    void unrecognizedFilenameDoesNotResolve() {
        assertThat(resolver.parseFilename("notes.txt")).isEmpty();
        assertThat(resolver.parseFilename("Xyz2026.txt")).isEmpty();
        assertThat(resolver.parseFilename("Oct.txt")).isEmpty();
        assertThat(resolver.parseFilename("strange-dream.txt")).isEmpty();
    }

    @Test
    void twoDigitYearFilenameDoesNotResolveWithoutDirectoryContext() {
        // Ambiguous in isolation (could be 19xx or 20xx) — only resolveYearDirectory, which
        // knows the year from the containing directory, can safely handle these.
        assertThat(resolver.parseFilename("dec92.txt")).isEmpty();
    }

    @Test
    void filenameForBuildsCanonicalThreeLetterName() {
        assertThat(resolver.filenameFor(YearMonth.of(2026, Month.JULY))).isEqualTo("Jul2026.txt");
    }

    @Test
    void resolveYearDirectoryIgnoresUnrecognizedFilesWithoutFailing(@TempDir Path tempDir) throws IOException {
        Path yearDir = Files.createDirectory(tempDir.resolve("2026"));
        Files.createFile(yearDir.resolve("Jul2026.txt"));
        Files.createFile(yearDir.resolve("Aug2026.txt"));
        Files.createFile(yearDir.resolve("readme.md"));
        Files.createFile(yearDir.resolve("notes.txt"));

        Map<YearMonth, Path> result = resolver.resolveYearDirectory(yearDir);

        assertThat(result).containsOnlyKeys(
                YearMonth.of(2026, Month.JULY),
                YearMonth.of(2026, Month.AUGUST));
    }

    @Test
    void resolveYearDirectoryUsesDirectoryNameForTwoDigitYearFilenames(@TempDir Path tempDir) throws IOException {
        Path yearDir = Files.createDirectory(tempDir.resolve("1992"));
        Files.createFile(yearDir.resolve("dec92.txt"));

        Map<YearMonth, Path> result = resolver.resolveYearDirectory(yearDir);

        assertThat(result).containsOnlyKeys(YearMonth.of(1992, Month.DECEMBER));
    }

    @Test
    void resolveYearDirectoryResolvesMixOfNamingConventions(@TempDir Path tempDir) throws IOException {
        Path yearDir = Files.createDirectory(tempDir.resolve("2019"));
        Files.createFile(yearDir.resolve("Sept2019.txt"));
        Files.createFile(yearDir.resolve("October2019.txt"));
        Files.createFile(yearDir.resolve("November2019.txt"));

        Map<YearMonth, Path> result = resolver.resolveYearDirectory(yearDir);

        assertThat(result).containsOnlyKeys(
                YearMonth.of(2019, Month.SEPTEMBER),
                YearMonth.of(2019, Month.OCTOBER),
                YearMonth.of(2019, Month.NOVEMBER));
    }

    @Test
    void resolveYearDirectoryIgnoresNonYearShapedDirectoryName(@TempDir Path tempDir) throws IOException {
        Path notAYear = Files.createDirectory(tempDir.resolve("scratch"));
        Files.createFile(notAYear.resolve("Jul2026.txt"));

        assertThat(resolver.resolveYearDirectory(notAYear)).isEmpty();
    }

    @Test
    void resolveYearDirectoryOnMissingDirectoryReturnsEmptyMap(@TempDir Path tempDir) throws IOException {
        Path missing = tempDir.resolve("2026");

        assertThat(resolver.resolveYearDirectory(missing)).isEmpty();
    }
}
