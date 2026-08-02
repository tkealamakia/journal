package com.journal.repository;

import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;

/**
 * Splices individual entries into a month file without re-rendering untouched blocks,
 * so unrelated entries in the same file stay byte-identical across writes.
 */
@Component
public class EntrySerializer {

    private static final DateTimeFormatter HEADER_FORMAT =
            DateTimeFormatter.ofPattern("EEEE, MMMM d, yyyy", Locale.ENGLISH);

    public void update(Path monthFile, LocalDate date, String body) throws IOException {
        if (!Files.exists(monthFile)) {
            throw new EntryNotFoundException(date);
        }

        List<RawBlock> blocks = split(TextFileReader.readString(monthFile));
        int index = indexOfDate(blocks, date);
        if (index < 0) {
            throw new EntryNotFoundException(date);
        }

        String headerLine = headerLineOf(blocks.get(index));
        boolean isLast = index == blocks.size() - 1;
        blocks.set(index, new RawBlock(date, render(headerLine, body, isLast)));

        writeAtomically(monthFile, reassemble(blocks));
    }

    public void create(Path monthFile, LocalDate date, String body) throws IOException {
        List<RawBlock> blocks = Files.exists(monthFile)
                ? split(TextFileReader.readString(monthFile))
                : new ArrayList<>();

        if (indexOfDate(blocks, date) >= 0) {
            throw new EntryAlreadyExistsException(date);
        }

        int insertAt = 0;
        while (insertAt < blocks.size() && blocks.get(insertAt).date().isBefore(date)) {
            insertAt++;
        }
        boolean newBlockIsLast = insertAt == blocks.size();

        String headerLine = HEADER_FORMAT.format(date);
        blocks.add(insertAt, new RawBlock(date, render(headerLine, body, newBlockIsLast)));

        if (newBlockIsLast && insertAt > 0) {
            // The block that used to be last no longer is; fix its separator up from
            // "no trailing separator" to "two blank lines before the next header".
            RawBlock formerlyLast = blocks.get(insertAt - 1);
            String formerHeaderLine = headerLineOf(formerlyLast);
            String formerBody = bodyOf(formerlyLast);
            blocks.set(insertAt - 1,
                    new RawBlock(formerlyLast.date(), render(formerHeaderLine, formerBody, false)));
        }

        writeAtomically(monthFile, reassemble(blocks));
    }

    private String render(String headerLine, String body, boolean isLast) {
        String trailingSeparator = isLast ? "\n" : "\n\n\n";
        return headerLine + "\n\n" + body.replace("\r\n", "\n").strip() + trailingSeparator;
    }

    private String headerLineOf(RawBlock block) {
        int firstNewline = block.rawText().indexOf('\n');
        return block.rawText().substring(0, firstNewline);
    }

    private String bodyOf(RawBlock block) {
        int firstNewline = block.rawText().indexOf('\n');
        return block.rawText().substring(firstNewline + 1).stripTrailing().stripLeading();
    }

    private List<RawBlock> split(String content) {
        List<Integer> starts = new ArrayList<>();
        List<LocalDate> dates = new ArrayList<>();
        Matcher matcher = HeaderPattern.IN_CONTENT.matcher(content);
        while (matcher.find()) {
            starts.add(matcher.start());
            dates.add(HeaderPattern.parse(matcher).date());
        }

        List<RawBlock> blocks = new ArrayList<>();
        for (int i = 0; i < starts.size(); i++) {
            int start = starts.get(i);
            int end = (i + 1 < starts.size()) ? starts.get(i + 1) : content.length();
            blocks.add(new RawBlock(dates.get(i), content.substring(start, end)));
        }
        return blocks;
    }

    private int indexOfDate(List<RawBlock> blocks, LocalDate date) {
        for (int i = 0; i < blocks.size(); i++) {
            if (blocks.get(i).date().equals(date)) {
                return i;
            }
        }
        return -1;
    }

    private String reassemble(List<RawBlock> blocks) {
        StringBuilder sb = new StringBuilder();
        for (RawBlock block : blocks) {
            sb.append(block.rawText());
        }
        return sb.toString();
    }

    private void writeAtomically(Path monthFile, String content) throws IOException {
        Files.createDirectories(monthFile.getParent());
        Path tmp = Files.createTempFile(monthFile.getParent(), monthFile.getFileName().toString(), ".tmp");
        Files.writeString(tmp, content);
        Files.move(tmp, monthFile, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    }

    private record RawBlock(LocalDate date, String rawText) {
    }
}
