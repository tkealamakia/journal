package com.journal.repository;

import com.journal.model.JournalEntry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class MonthFileParserTest {

    private final MonthFileParser parser = new MonthFileParser();

    @Test
    void multiEntryFileSplitsCorrectly() throws IOException {
        List<JournalEntry> entries = parseFixture("multi-entry.txt");

        assertThat(entries).hasSize(2);
        assertThat(entries.get(0).date()).isEqualTo(LocalDate.of(2026, 7, 26));
        assertThat(entries.get(0).body()).isEqualTo("Here is what a normal entry looks like");
        assertThat(entries.get(1).date()).isEqualTo(LocalDate.of(2026, 7, 27));
        assertThat(entries.get(1).body()).isEqualTo("Here is the next entry.");
    }

    @Test
    void lastEntryHasNoTrailingSeparatorArtifacts() throws IOException {
        List<JournalEntry> entries = parseFixture("multi-entry.txt");

        assertThat(entries.get(1).body()).doesNotContain("\n\n").doesNotEndWith("\n");
    }

    @Test
    void singleEntryFileParsesAndRightTrimsTrailingBlankLines() throws IOException {
        List<JournalEntry> entries = parseFixture("single-entry.txt");

        assertThat(entries).hasSize(1);
        assertThat(entries.get(0).date()).isEqualTo(LocalDate.of(2026, 7, 26));
        assertThat(entries.get(0).body()).isEqualTo("Just one entry in this file.");
    }

    @Test
    void multiParagraphBodyPreservesInternalBlankLines() throws IOException {
        List<JournalEntry> entries = parseFixture("multi-paragraph.txt");

        assertThat(entries).hasSize(1);
        assertThat(entries.get(0).body()).isEqualTo("Paragraph one.\n\nParagraph two after a blank line.");
    }

    @Test
    void unpaddedSingleDigitDayParses() throws IOException {
        List<JournalEntry> entries = parseFixture("unpadded-day.txt");

        assertThat(entries).hasSize(1);
        assertThat(entries.get(0).date()).isEqualTo(LocalDate.of(2026, 7, 4));
        assertThat(entries.get(0).weekdayMismatch()).isFalse();
    }

    @Test
    void weekdayDateMismatchIsFlaggedNotFatal() throws IOException {
        List<JournalEntry> entries = parseFixture("weekday-mismatch.txt");

        assertThat(entries).hasSize(1);
        assertThat(entries.get(0).date()).isEqualTo(LocalDate.of(2026, 7, 26));
        assertThat(entries.get(0).weekdayMismatch()).isTrue();
    }

    @Test
    void headerWithoutWeekdayParsesCorrectlyAndIsNotFlaggedAsMismatch() throws IOException {
        // Real archives aren't consistent about including the weekday, especially in early
        // entries — a missing weekday must not be treated as a mismatch (there's nothing to
        // mismatch) and must not stop the header from being recognized as an entry boundary.
        List<JournalEntry> entries = parseFixture("no-weekday.txt");

        assertThat(entries).hasSize(1);
        assertThat(entries.get(0).date()).isEqualTo(LocalDate.of(1993, 1, 2));
        assertThat(entries.get(0).weekdayMismatch()).isFalse();
        assertThat(entries.get(0).body()).isEqualTo("Early entries didn't include a day of the week.");
    }

    @Test
    void headerWithWeekdayButNoCommaAfterItParsesCorrectly() throws IOException {
        // Some real entries have the weekday but omit the comma after it, e.g.
        // "Monday April 1, 1996" instead of "Monday, April 1, 1996".
        List<JournalEntry> entries = parseFixture("no-comma-after-weekday.txt");

        assertThat(entries).hasSize(1);
        assertThat(entries.get(0).date()).isEqualTo(LocalDate.of(1996, 4, 1));
        assertThat(entries.get(0).weekdayMismatch()).isFalse();
        assertThat(entries.get(0).body()).isEqualTo("Some entries have a weekday but no comma after it.");
    }

    @Test
    void zeroHeaderMatchesReturnsEmptyListWithoutThrowing() throws IOException {
        List<JournalEntry> entries = parseFixture("no-headers.txt");

        assertThat(entries).isEmpty();
    }

    @Test
    void nonUtf8FileFallsBackToLegacyDecodingInsteadOfThrowing(@TempDir Path dir) throws IOException {
        // Archives spanning decades can predate UTF-8 becoming the default text encoding.
        // 0x92 is not a valid standalone UTF-8 byte, but is a legitimate Windows-1252/
        // ISO-8859-1 byte (a "smart quote" in Windows-1252) — exactly the kind of byte an
        // old plain-text editor could have written.
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        bytes.writeBytes("Sunday, July 26, 2026\n\nlegacy byte: ".getBytes(StandardCharsets.US_ASCII));
        bytes.write(0x92);
        bytes.writeBytes(" end.\n".getBytes(StandardCharsets.US_ASCII));

        Path file = dir.resolve("Jul2026.txt");
        Files.write(file, bytes.toByteArray());

        List<JournalEntry> entries = parser.parseFile(file);

        assertThat(entries).hasSize(1);
        assertThat(entries.get(0).date()).isEqualTo(LocalDate.of(2026, 7, 26));
        assertThat(entries.get(0).body()).startsWith("legacy byte: ").endsWith(" end.");
    }

    private List<JournalEntry> parseFixture(String name) throws IOException {
        return parser.parseFile(fixturePath(name));
    }

    private Path fixturePath(String name) {
        try {
            return Paths.get(getClass().getClassLoader().getResource("parser/" + name).toURI());
        } catch (URISyntaxException e) {
            throw new RuntimeException(e);
        }
    }
}
