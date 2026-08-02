package com.journal.repository;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Reads a text file as UTF-8, falling back to ISO-8859-1 (which can decode any byte sequence)
 * if it isn't valid UTF-8. Real archives can span decades and predate UTF-8 becoming the
 * default text encoding, so some files are in a legacy 8-bit encoding — better to decode them
 * imperfectly than to fail outright. Used by both the read path (parsing) and the write path
 * (splicing edits) so a file's encoding is handled consistently everywhere it's touched.
 */
public final class TextFileReader {

    private static final Logger log = LoggerFactory.getLogger(TextFileReader.class);

    public static String readString(Path file) throws IOException {
        byte[] bytes = Files.readAllBytes(file);
        try {
            CharsetDecoder strictUtf8 = StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT);
            return strictUtf8.decode(ByteBuffer.wrap(bytes)).toString();
        } catch (CharacterCodingException e) {
            log.warn("{} is not valid UTF-8; decoding as ISO-8859-1 instead", file);
            return new String(bytes, StandardCharsets.ISO_8859_1);
        }
    }

    private TextFileReader() {
    }
}
