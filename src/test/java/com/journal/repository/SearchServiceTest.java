package com.journal.repository;

import com.journal.model.AdjacentEntries;
import com.journal.model.JournalEntry;
import com.journal.model.SearchResult;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class SearchServiceTest {

    private final SearchService searchService = new SearchService(new MonthFileParser(), new MonthFileNameResolver());

    @Test
    void findsKnownSubstringAcrossMultipleFilesAndYears(@TempDir Path baseDir) throws IOException {
        writeMonthFile(baseDir, "2005", "Jan2005.txt",
                "Sunday, January 2, 2005\n\nA wonderful trip to the coast.\n");
        writeMonthFile(baseDir, "2026", "Jul2026.txt",
                "Sunday, July 26, 2026\n\nHere is what a normal entry looks like\n\n\n"
                        + "Monday, July 27, 2026\n\nAnother wonderful day at work.\n");

        List<SearchResult> results = searchService.search(baseDir, "wonderful");

        assertThat(results)
                .extracting(SearchResult::date)
                .containsExactlyInAnyOrder(LocalDate.of(2005, 1, 2), LocalDate.of(2026, 7, 27));
    }

    @Test
    void searchIsCaseInsensitive(@TempDir Path baseDir) throws IOException {
        writeMonthFile(baseDir, "2026", "Jul2026.txt",
                "Sunday, July 26, 2026\n\nHere is what a NORMAL entry looks like\n");

        List<SearchResult> results = searchService.search(baseDir, "normal");

        assertThat(results).extracting(SearchResult::date).containsExactly(LocalDate.of(2026, 7, 26));
    }

    @Test
    void noMatchesReturnsEmptyListNotError(@TempDir Path baseDir) throws IOException {
        writeMonthFile(baseDir, "2026", "Jul2026.txt",
                "Sunday, July 26, 2026\n\nHere is what a normal entry looks like\n");

        List<SearchResult> results = searchService.search(baseDir, "nonexistentword");

        assertThat(results).isEmpty();
    }

    @Test
    void ignoresFilesOutsideYearShapedDirectoriesAndUnrecognizedFilenames(@TempDir Path baseDir) throws IOException {
        writeMonthFile(baseDir, "2026", "Jul2026.txt",
                "Sunday, July 26, 2026\n\nA wonderful match.\n");
        // Not a year-shaped directory: should be ignored even though it contains a matching .txt file.
        writeMonthFile(baseDir, "notes", "scratch.txt", "wonderful but not a journal entry");
        // Year-shaped directory, but the file itself isn't a recognized month filename: should be ignored.
        writeMonthFile(baseDir, "2026", "notes.txt", "wonderful stray file");

        List<SearchResult> results = searchService.search(baseDir, "wonderful");

        assertThat(results).extracting(SearchResult::date).containsExactly(LocalDate.of(2026, 7, 26));
    }

    @Test
    void oneUnreadableFileDoesNotFailSearchAcrossTheRestOfTheArchive(@TempDir Path baseDir) throws IOException {
        writeMonthFile(baseDir, "2026", "Jul2026.txt", "Sunday, July 26, 2026\n\nA wonderful match.\n");
        writeMonthFile(baseDir, "2027", "Jan2027.txt", "placeholder — parser is mocked for this file");

        Path healthyFile = baseDir.resolve("2026").resolve("Jul2026.txt");
        Path brokenFile = baseDir.resolve("2027").resolve("Jan2027.txt");

        MonthFileParser mockParser = mock(MonthFileParser.class);
        when(mockParser.parseFile(eq(healthyFile))).thenReturn(
                List.of(new JournalEntry(LocalDate.of(2026, 7, 26), "A wonderful match.", false)));
        when(mockParser.parseFile(eq(brokenFile))).thenThrow(new IOException("simulated unreadable file"));

        SearchService service = new SearchService(mockParser, new MonthFileNameResolver());

        List<SearchResult> results = service.search(baseDir, "wonderful");

        assertThat(results).extracting(SearchResult::date).containsExactly(LocalDate.of(2026, 7, 26));
    }

    @Test
    void findAdjacentReturnsNearestEntriesOnEitherSideAcrossYears(@TempDir Path baseDir) throws IOException {
        writeMonthFile(baseDir, "1993", "Jan1993.txt",
                "Saturday, January 2, 1993\n\nAn old entry.\n\n\n"
                        + "Friday, January 15, 1993\n\nAnother old entry.\n");
        writeMonthFile(baseDir, "2026", "Jul2026.txt",
                "Sunday, July 26, 2026\n\nA recent entry.\n");

        AdjacentEntries adjacent = searchService.findAdjacent(baseDir, LocalDate.of(2000, 1, 1));

        assertThat(adjacent.previous()).isEqualTo(LocalDate.of(1993, 1, 15));
        assertThat(adjacent.next()).isEqualTo(LocalDate.of(2026, 7, 26));
    }

    @Test
    void findAdjacentReturnsNullOnSidesWithNoEntries(@TempDir Path baseDir) throws IOException {
        writeMonthFile(baseDir, "2026", "Jul2026.txt", "Sunday, July 26, 2026\n\nOnly entry.\n");

        AdjacentEntries adjacent = searchService.findAdjacent(baseDir, LocalDate.of(2026, 7, 26));

        assertThat(adjacent.previous()).isNull();
        assertThat(adjacent.next()).isNull();
    }

    @Test
    void findAdjacentPicksTheNearestNeighborsWithinTheSameFile(@TempDir Path baseDir) throws IOException {
        writeMonthFile(baseDir, "2026", "Jul2026.txt",
                "Sunday, July 5, 2026\n\nFirst.\n\n\n"
                        + "Sunday, July 12, 2026\n\nMiddle.\n\n\n"
                        + "Sunday, July 19, 2026\n\nLast.\n");

        AdjacentEntries adjacent = searchService.findAdjacent(baseDir, LocalDate.of(2026, 7, 12));

        assertThat(adjacent.previous()).isEqualTo(LocalDate.of(2026, 7, 5));
        assertThat(adjacent.next()).isEqualTo(LocalDate.of(2026, 7, 19));
    }

    private void writeMonthFile(Path baseDir, String year, String filename, String content) throws IOException {
        Path yearDir = baseDir.resolve(year);
        Files.createDirectories(yearDir);
        Files.writeString(yearDir.resolve(filename), content);
    }
}
