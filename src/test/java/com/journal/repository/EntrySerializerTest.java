package com.journal.repository;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class EntrySerializerTest {

    private static final DateTimeFormatter HEADER_FORMAT =
            DateTimeFormatter.ofPattern("EEEE, MMMM d, yyyy", Locale.ENGLISH);

    private final EntrySerializer serializer = new EntrySerializer();

    @Test
    void updatingEntryLeavesOtherEntryByteIdentical(@TempDir Path dir) throws IOException {
        LocalDate july26 = LocalDate.of(2026, 7, 26);
        LocalDate july27 = LocalDate.of(2026, 7, 27);
        String entryB = header(july27) + "\n\nHere is the next entry.\n";
        Path file = dir.resolve("Jul2026.txt");
        Files.writeString(file, header(july26) + "\n\nHere is what a normal entry looks like\n\n\n" + entryB);

        serializer.update(file, july26, "Updated body text.");

        String content = Files.readString(file);
        assertThat(content).endsWith(entryB);
        assertThat(content).isEqualTo(header(july26) + "\n\nUpdated body text.\n\n\n" + entryB);
    }

    @Test
    void updatingALegacyEntryWithoutAWeekdayPreservesItsOriginalHeaderStyle(@TempDir Path dir) throws IOException {
        // Early real entries omit the weekday (e.g. "January 2, 1993" instead of "Sunday,
        // January 2, 1993"). Editing one must find it correctly and must not rewrite its
        // header into the canonical weekday-included style — only the body changes.
        LocalDate date = LocalDate.of(1993, 1, 2);
        Path file = dir.resolve("Jan1993.txt");
        Files.writeString(file, "January 2, 1993\n\nOriginal body.\n");

        serializer.update(file, date, "Updated body.");

        assertThat(Files.readString(file)).isEqualTo("January 2, 1993\n\nUpdated body.\n");
    }

    @Test
    void updatingANonUtf8FileSucceedsAndRewritesTheWholeFileAsValidUtf8(@TempDir Path dir) throws IOException {
        // Editing a legacy-encoded file must not crash (it used to: EntrySerializer read raw
        // files with strict UTF-8 decoding). Since the whole file gets reassembled and written
        // back out on any edit, this also "heals" the file to valid UTF-8 as a side effect —
        // no separate bulk-conversion pass needed for files the app actually touches.
        LocalDate date = LocalDate.of(1993, 1, 2);
        Path file = dir.resolve("Jan1993.txt");
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        bytes.writeBytes("January 2, 1993\n\nlegacy byte: ".getBytes(StandardCharsets.US_ASCII));
        bytes.write(0x92); // invalid standalone UTF-8 byte, valid ISO-8859-1
        bytes.writeBytes(" end.\n".getBytes(StandardCharsets.US_ASCII));
        Files.write(file, bytes.toByteArray());

        serializer.update(file, date, "Updated body.");

        byte[] resultBytes = Files.readAllBytes(file);
        assertThat(resultBytes).isEqualTo("January 2, 1993\n\nUpdated body.\n".getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void createAppendsAsNewLastEntryAndFixesPreviousSeparator(@TempDir Path dir) throws IOException {
        LocalDate july26 = LocalDate.of(2026, 7, 26);
        LocalDate july28 = LocalDate.of(2026, 7, 28);
        Path file = dir.resolve("Jul2026.txt");
        Files.writeString(file, header(july26) + "\n\nHere is what a normal entry looks like\n");

        serializer.create(file, july28, "New last entry.");

        String expected = header(july26) + "\n\nHere is what a normal entry looks like\n\n\n"
                + header(july28) + "\n\nNew last entry.\n";
        assertThat(Files.readString(file)).isEqualTo(expected);
    }

    @Test
    void backdatedCreateSplicesBetweenTwoEntriesWithCorrectSeparatorsOnBothSides(@TempDir Path dir)
            throws IOException {
        LocalDate july26 = LocalDate.of(2026, 7, 26);
        LocalDate july27 = LocalDate.of(2026, 7, 27);
        LocalDate july29 = LocalDate.of(2026, 7, 29);
        Path file = dir.resolve("Jul2026.txt");
        Files.writeString(file,
                header(july26) + "\n\nBody A\n\n\n" + header(july29) + "\n\nBody C\n");

        serializer.create(file, july27, "Body B spliced in.");

        String expected = header(july26) + "\n\nBody A\n\n\n"
                + header(july27) + "\n\nBody B spliced in.\n\n\n"
                + header(july29) + "\n\nBody C\n";
        assertThat(Files.readString(file)).isEqualTo(expected);
    }

    @Test
    void createOnNewMonthFileProducesWellFormedSingleEntryFile(@TempDir Path dir) throws IOException {
        LocalDate july26 = LocalDate.of(2026, 7, 26);
        Path file = dir.resolve("Jul2026.txt");

        serializer.create(file, july26, "First entry ever.");

        assertThat(Files.readString(file)).isEqualTo(header(july26) + "\n\nFirst entry ever.\n");
    }

    @Test
    void createNormalizesCrlfLineEndingsFromBrowserFormSubmissions(@TempDir Path dir) throws IOException {
        // Browsers submit <textarea> content with \r\n line endings regardless of OS; writing
        // that straight to disk shows up as ^M in vim. The body must be normalized to \n.
        LocalDate july26 = LocalDate.of(2026, 7, 26);
        Path file = dir.resolve("Jul2026.txt");

        serializer.create(file, july26, "Line one.\r\nLine two.\r\n\r\nLine four.");

        assertThat(Files.readString(file))
                .isEqualTo(header(july26) + "\n\nLine one.\nLine two.\n\nLine four.\n");
    }

    @Test
    void updateDoesNotLeaveAPerFileBackupOnDisk(@TempDir Path dir) throws IOException {
        // The app used to write a .bak copy on every edit; that was removed in favor of no
        // automatic per-file backups (maintenance tools still make their own full-archive
        // backup before --apply, which is separate from this).
        LocalDate july26 = LocalDate.of(2026, 7, 26);
        Path file = dir.resolve("Jul2026.txt");
        Files.writeString(file, header(july26) + "\n\nOriginal body.\n");

        serializer.update(file, july26, "Changed body.");

        assertThat(dir.resolve("Jul2026.txt.bak")).doesNotExist();
    }

    @Test
    void updateOnNonExistentDateThrowsNotFound(@TempDir Path dir) throws IOException {
        LocalDate july26 = LocalDate.of(2026, 7, 26);
        LocalDate july27 = LocalDate.of(2026, 7, 27);
        Path file = dir.resolve("Jul2026.txt");
        Files.writeString(file, header(july26) + "\n\nOnly entry.\n");

        assertThatThrownBy(() -> serializer.update(file, july27, "x"))
                .isInstanceOf(EntryNotFoundException.class);
    }

    @Test
    void updateOnMissingFileThrowsNotFound(@TempDir Path dir) {
        Path file = dir.resolve("Jul2026.txt");

        assertThatThrownBy(() -> serializer.update(file, LocalDate.of(2026, 7, 26), "x"))
                .isInstanceOf(EntryNotFoundException.class);
    }

    @Test
    void createOnExistingDateThrowsConflict(@TempDir Path dir) throws IOException {
        LocalDate july26 = LocalDate.of(2026, 7, 26);
        Path file = dir.resolve("Jul2026.txt");
        Files.writeString(file, header(july26) + "\n\nOriginal.\n");

        assertThatThrownBy(() -> serializer.create(file, july26, "dup"))
                .isInstanceOf(EntryAlreadyExistsException.class);
    }

    private String header(LocalDate date) {
        return HEADER_FORMAT.format(date);
    }
}
