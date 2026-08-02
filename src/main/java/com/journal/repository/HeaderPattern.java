package com.journal.repository;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.Month;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class HeaderPattern {

    // The weekday prefix is optional: a real, decades-spanning archive isn't consistent about
    // including it (e.g. early entries are just "January 2, 1993"). When present, the comma
    // after it is also optional (some entries are "Monday April 1, 1996" with no comma). Day
    // is 1-2 digits so both "2" and zero-padded "02" already match.
    private static final String CORE =
            "(?:(Monday|Tuesday|Wednesday|Thursday|Friday|Saturday|Sunday),? )?"
                    + "(January|February|March|April|May|June|July|August|September|October|November|December) "
                    + "(\\d{1,2}), (\\d{4})";

    /** Matches a single line in full, e.g. via {@code Matcher#matches()}. */
    public static final Pattern LINE = Pattern.compile(CORE);

    /** Matches header lines anywhere within a multi-line content string. */
    public static final Pattern IN_CONTENT = Pattern.compile("(?m)^" + CORE + "$");

    /** {@code statedWeekday} is null when the header omitted it. */
    public record Parsed(DayOfWeek statedWeekday, LocalDate date) {
    }

    public static Parsed parse(Matcher matcher) {
        DayOfWeek weekday = matcher.group(1) != null ? DayOfWeek.valueOf(matcher.group(1).toUpperCase()) : null;
        Month month = Month.valueOf(matcher.group(2).toUpperCase());
        int day = Integer.parseInt(matcher.group(3));
        int year = Integer.parseInt(matcher.group(4));
        return new Parsed(weekday, LocalDate.of(year, month, day));
    }

    private HeaderPattern() {
    }
}
