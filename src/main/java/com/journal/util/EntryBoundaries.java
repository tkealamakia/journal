package com.journal.util;

import java.util.List;

/**
 * Shared logic for one-off archive maintenance tools: deciding whether a given line sits
 * where a real entry boundary belongs. Callers are still responsible for checking the line
 * itself matches {@link com.journal.repository.HeaderPattern#LINE} — this only checks the
 * surrounding structure.
 */
public final class EntryBoundaries {

    /**
     * A line is only treated as a real entry boundary if it's the very first line of the
     * file, or preceded by at least one blank line — and always followed by the blank line
     * before the body. Real archives aren't consistent about the separator between entries
     * (one blank line in some eras, two in others), so this accepts either rather than
     * requiring an exact count. A date-shaped line embedded directly in a paragraph (with
     * prose immediately before and after, not blank lines) still won't match this shape.
     */
    public static boolean isConfirmedHeaderPosition(List<String> lines, int i) {
        boolean followedByBlank = i + 1 < lines.size() && lines.get(i + 1).isBlank();
        boolean atStart = i == 0;
        boolean precededByBlank = i >= 1 && lines.get(i - 1).isBlank();
        return followedByBlank && (atStart || precededByBlank);
    }

    private EntryBoundaries() {
    }
}
