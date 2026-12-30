/*
 * DBeaver - Universal Database Manager
 * Copyright (C) 2010-2026 DBeaver Corp and others
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.jkiss.utils.time;

import org.jkiss.code.NotNull;

import java.sql.Timestamp;
import java.text.FieldPosition;
import java.text.ParsePosition;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Formatter adapted to support nanoseconds from java.sql.Timestamp.
 */
public class ExtendedDateFormat extends SimpleDateFormat {

    private static final String NINE_ZEROES = "000000000";
    private static final int MAX_NANO_LENGTH = 8;
    // Unicode noncharacter, which text normally does not contain
    private static final char NANO_MARKER = '\uFFFF';

    // Index of the fraction in the pattern without the fraction
    private int nanoStart = -1;
    private int nanoLength;
    private boolean nanoOptional;
    private String nanoPrefix, nanoPostfix;

    public ExtendedDateFormat(@NotNull String pattern) {
        this(pattern, Locale.getDefault());
    }

    public ExtendedDateFormat(@NotNull String pattern, @NotNull Locale locale) {
        super(stripNanos(pattern), locale);

        String nanoPattern = removeEmptyBrackets(pattern);
        int start = findNanos(nanoPattern);
        if (start < 0) {
            return;
        }
        int end = getBlockEnd(nanoPattern, start);
        nanoStart = getJoinIndex(nanoPattern, start, end);
        nanoOptional = nanoPattern.charAt(start) == '[';
        if (!nanoOptional) {
            nanoLength = end - start;
            return;
        }
        for (int k = start + 1; k < end - 1; k++) {
            if (isNanoLetter(nanoPattern.charAt(k))) {
                nanoLength++;
                if (nanoPrefix == null) {
                    nanoPrefix = nanoPattern.substring(start + 1, k);
                }
            }
        }
        nanoPostfix = nanoPattern.substring(start + 1 + nanoPrefix.length() + nanoLength, end - 1);
    }

    @Override
    public StringBuffer format(@NotNull Date date, @NotNull StringBuffer toAppendTo, @NotNull FieldPosition pos) {
        int dateStart = toAppendTo.length();
        StringBuffer result = super.format(date, toAppendTo, pos);
        if (nanoStart >= 0) {
            long nanos;
            if (date instanceof Timestamp) {
                nanos = ((Timestamp) date).getNanos();
            } else {
                // Extract milliseconds from Date and convert to nanoseconds
                nanos = (date.getTime() % 1000) * 1_000_000;
                if (nanos < 0) {
                    nanos += 1_000_000_000; // Handle negative milliseconds
                }
            }
            if (!nanoOptional || nanos > 0) {
                StringBuilder nanosRes = new StringBuilder(nanoLength);
                // Append nanos value in the end
                if (nanoPrefix != null) {
                    nanosRes.append(nanoPrefix);
                }
                String nanoStr = String.valueOf(nanos);

                // nanoStr must be a string of exactly 9 chars in length. Pad with leading "0" if not
                int nbZeroesToPad = 9 - nanoStr.length();
                if (nbZeroesToPad > 0) {
                    nanoStr = NINE_ZEROES.substring(0, nbZeroesToPad) + nanoStr;
                }

                if (nanoLength < nanoStr.length()) {
                    // Truncate nanos string to fit in the pattern
                    nanoStr = nanoStr.substring(0, nanoLength);
                } else {
                    // Pad with 0s
                    int padLength = nanoLength - nanoStr.length();
                    if (padLength > 0) {
                        nanosRes.append("0".repeat(padLength));
                    }
                }
                nanosRes.append(nanoStr);
                if (nanoPostfix != null) {
                    nanosRes.append(nanoPostfix);
                }
                insertNanos(result, dateStart, date, nanosRes);
            }
        }
        return result;
    }

    /**
     * Adds the fraction to the date printed at {@code dateStart}. The index of the fraction in the pattern can't be used
     * as its index in the text, because a printed field can be longer or shorter than its pattern letters.
     */
    private void insertNanos(@NotNull StringBuffer result, int dateStart, @NotNull Date date, @NotNull CharSequence nanos) {
        String pattern = toPattern();
        if (nanoStart >= pattern.length()) {
            result.append(nanos);
            return;
        }
        char marker = NANO_MARKER;
        while (pattern.indexOf(marker) >= 0) {
            marker--;
        }
        // The clone has the same calendar, time zone and symbols
        ExtendedDateFormat markedFormat = (ExtendedDateFormat) clone();
        markedFormat.nanoStart = -1;
        markedFormat.applyPattern(pattern.substring(0, nanoStart) + marker + pattern.substring(nanoStart));
        String text = markedFormat.format(date).replace(String.valueOf(marker), nanos);
        result.replace(dateStart, result.length(), text);
    }

    @Override
    public Date parse(@NotNull String text, @NotNull ParsePosition pos) {
        Date date = super.parse(text, pos);
        if (date == null) {
            return null;
        }
        int index = pos.getIndex();
        if (index < text.length() && nanoStart >= 0) {
            long nanos = 0;
            if (nanoPrefix != null) {
                index += nanoPrefix.length();
            }
            for (int i = 0; i < nanoLength; i++) {
                int digitPos = index + i;
                if (digitPos == text.length()) {
                    break;
                }
                char c = text.charAt(digitPos);
                if (!Character.isDigit(c)) {
                    pos.setErrorIndex(index);
                    pos.setIndex(index);
                    //throw new ParseException("Invalid nanosecond character at pos " + digitPos + ": " + c, index);
                    return null;
                }
                long digit = ((int)c - (int)'0');
                for (int k = MAX_NANO_LENGTH - i; k > 0; k--) {
                    digit *= 10;
                }
                nanos += digit;
            }
            if (nanos > 0) {
                Timestamp ts = new Timestamp(date.getTime());
                ts.setNanos((int)nanos);
                return ts;
            }
        }
        return date;
    }

    @NotNull
    private static String stripNanos(@NotNull String pattern) {
        String nanoPattern = removeEmptyBrackets(pattern);
        int start = findNanos(nanoPattern);
        return start < 0 ? nanoPattern : removeNanos(nanoPattern, start, getBlockEnd(nanoPattern, start));
    }

    /**
     * Removes the first brackets if they come before the fraction and don't contain it.
     */
    @NotNull
    private static String removeEmptyBrackets(@NotNull String pattern) {
        int start = findBlock(pattern, 0);
        if (start < 0) {
            return pattern;
        }
        int end = getBlockEnd(pattern, start);
        return hasNanoLetter(pattern, start, end) ? pattern : removeNanos(pattern, start, end);
    }

    /**
     * Returns the index of the fraction, or of the brackets that contain it, or -1.
     */
    private static int findNanos(@NotNull String pattern) {
        int start = findBlock(pattern, 0);
        while (start >= 0) {
            int end = getBlockEnd(pattern, start);
            if (hasNanoLetter(pattern, start, end)) {
                return start;
            }
            start = findBlock(pattern, end);
        }
        return -1;
    }

    /**
     * Returns the index of the next fraction letter or closed brackets outside quoted text, or -1.
     */
    private static int findBlock(@NotNull String pattern, int from) {
        for (int i = from; i < pattern.length(); i++) {
            char c = pattern.charAt(i);
            if (c == '\'') {
                int quoteEnd = pattern.indexOf('\'', i + 1);
                if (quoteEnd > 0) {
                    i = quoteEnd;
                }
            } else if (isNanoLetter(c) || c == '[' && pattern.indexOf(']', i) > 0) {
                return i;
            }
        }
        return -1;
    }

    private static int getBlockEnd(@NotNull String pattern, int start) {
        if (pattern.charAt(start) == '[') {
            return pattern.indexOf(']', start) + 1;
        }
        int end = start;
        while (end < pattern.length() && isNanoLetter(pattern.charAt(end))) {
            end++;
        }
        return end;
    }

    private static boolean hasNanoLetter(@NotNull String pattern, int start, int end) {
        for (int i = start; i < end; i++) {
            if (isNanoLetter(pattern.charAt(i))) {
                return true;
            }
        }
        return false;
    }

    private static boolean isNanoLetter(char c) {
        return c == 'f' || c == 'S';
    }

    @NotNull
    private static String removeNanos(@NotNull String pattern, int start, int end) {
        int joinIndex = getJoinIndex(pattern, start, end);
        return pattern.substring(0, joinIndex) + pattern.substring(end + start - joinIndex);
    }

    /**
     * Returns the index at which the parts of the pattern before {@code start} and from {@code end} are joined.
     * It is {@code start}, or one less when quoted text ends before the fraction and other quoted text starts after it.
     * Both of these quotes are left out then, because two quotes in a row are an escaped quote.
     */
    private static int getJoinIndex(@NotNull String pattern, int start, int end) {
        int quotesBefore = 0;
        while (quotesBefore < start && pattern.charAt(start - quotesBefore - 1) == '\'') {
            quotesBefore++;
        }
        int quotesAfter = 0;
        while (end + quotesAfter < pattern.length() && pattern.charAt(end + quotesAfter) == '\'') {
            quotesAfter++;
        }
        // An even number of quotes is only escaped quotes
        return quotesBefore % 2 == 1 && quotesAfter % 2 == 1 ? start - 1 : start;
    }
}
