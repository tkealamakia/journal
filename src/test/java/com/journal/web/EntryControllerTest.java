package com.journal.web;

import com.journal.config.JournalProperties;
import com.journal.model.EntrySummary;
import com.journal.repository.EntrySerializer;
import com.journal.repository.MonthFileNameResolver;
import com.journal.repository.MonthFileParser;
import com.journal.repository.SearchService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class EntryControllerTest {

    @Test
    void monthSummariesReturnsDateAndSnippetForEachEntry(@TempDir Path baseDir) throws IOException {
        Path yearDir = baseDir.resolve("2026");
        Files.createDirectories(yearDir);
        Files.writeString(yearDir.resolve("Jul2026.txt"),
                "Sunday, July 26, 2026\n\nHere is what a normal entry looks like\n\n\n"
                        + "Monday, July 27, 2026\n\nHere is the next entry.\n");

        EntryController controller = newController(baseDir);

        List<EntrySummary> summaries = controller.monthSummaries(2026, 7);

        assertThat(summaries).containsExactly(
                new EntrySummary(LocalDate.of(2026, 7, 26), "Here is what a normal entry looks like"),
                new EntrySummary(LocalDate.of(2026, 7, 27), "Here is the next entry."));
    }

    @Test
    void monthSummariesReturnsEmptyListWhenMonthFileDoesNotExist(@TempDir Path baseDir) {
        EntryController controller = newController(baseDir);

        assertThat(controller.monthSummaries(2026, 12)).isEmpty();
    }

    @Test
    void monthSummariesTruncatesLongBodiesWithEllipsis(@TempDir Path baseDir) throws IOException {
        Path yearDir = baseDir.resolve("2026");
        Files.createDirectories(yearDir);
        String longBody = "x".repeat(120);
        Files.writeString(yearDir.resolve("Jul2026.txt"), "Sunday, July 26, 2026\n\n" + longBody + "\n");

        EntryController controller = newController(baseDir);

        String snippet = controller.monthSummaries(2026, 7).get(0).snippet();
        assertThat(snippet).hasSize(81).endsWith("…");
    }

    @Test
    void monthSummariesFindsEntriesInAHistoricallyNamedFile(@TempDir Path baseDir) throws IOException {
        // Real archive uses a 2-digit year embedded in the filename itself, e.g. "dec92.txt".
        Path yearDir = baseDir.resolve("1992");
        Files.createDirectories(yearDir);
        Files.writeString(yearDir.resolve("dec92.txt"), "Tuesday, December 15, 1992\n\nAn old entry.\n");

        EntryController controller = newController(baseDir);

        assertThat(controller.monthSummaries(1992, 12)).containsExactly(
                new EntrySummary(LocalDate.of(1992, 12, 15), "An old entry."));
    }

    @Test
    void getEntryFindsEntryInAHistoricallyNamedFile(@TempDir Path baseDir) throws IOException {
        Path yearDir = baseDir.resolve("2019");
        Files.createDirectories(yearDir);
        Files.writeString(yearDir.resolve("Sept2019.txt"), "Sunday, September 1, 2019\n\nAn entry.\n");

        EntryController controller = newController(baseDir);

        var response = controller.getEntry(LocalDate.of(2019, 9, 1));

        assertThat(response.getStatusCode().value()).isEqualTo(200);
        assertThat(response.getBody().body()).isEqualTo("An entry.");
    }

    @Test
    void createEntryAppendsToAnExistingHistoricallyNamedFileRatherThanACanonicalDuplicate(
            @TempDir Path baseDir) throws IOException {
        Path yearDir = baseDir.resolve("2019");
        Files.createDirectories(yearDir);
        Path historicalFile = yearDir.resolve("Sept2019.txt");
        Files.writeString(historicalFile, "Sunday, September 1, 2019\n\nFirst entry.\n");

        EntryController controller = newController(baseDir);
        controller.createEntry(new EntryController.CreateEntryRequest(
                LocalDate.of(2019, 9, 2), "Second entry."));

        assertThat(Files.exists(historicalFile)).isTrue();
        assertThat(Files.exists(yearDir.resolve("Sep2019.txt"))).isFalse();
        assertThat(Files.readString(historicalFile)).contains("Second entry.");
    }

    private EntryController newController(Path baseDir) {
        JournalProperties properties = new JournalProperties(baseDir.toString());
        MonthFileNameResolver resolver = new MonthFileNameResolver();
        MonthFileParser parser = new MonthFileParser();
        EntrySerializer serializer = new EntrySerializer();
        SearchService searchService = new SearchService(parser, resolver);
        return new EntryController(properties, resolver, parser, serializer, searchService);
    }
}
