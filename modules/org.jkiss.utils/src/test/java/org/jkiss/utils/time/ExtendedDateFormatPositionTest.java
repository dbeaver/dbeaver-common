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
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.sql.Timestamp;
import java.text.FieldPosition;
import java.text.ParseException;
import java.time.Instant;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

import static org.junit.jupiter.api.Assertions.assertEquals;

public class ExtendedDateFormatPositionTest {

    @ParameterizedTest
    @CsvSource(quoteCharacter = '"', delimiter = '|', value = {
        // Fields longer than their pattern letters
        "d/M/yyyy H:mm:ss.SSS         | 2022-12-16T09:09:09.080Z | 16/12/2022 9:09:09.080",
        "M/d/yyyy h:mm:ss.SSS a       | 2022-12-16T09:09:09.080Z | 12/16/2022 9:09:09.080 AM",
        "dd MMMM yyyy HH:mm:ss.SSS    | 2022-12-16T09:09:09.080Z | 16 December 2022 09:09:09.080",
        "d/M/yyyy H:mm:ss[.fff] a     | 2022-12-16T19:09:09.080Z | 16/12/2022 19:09:09.080 PM",
        // Shorter than their pattern letters
        "d MMMM yyyy HH:mm:ss.SSS     | 2022-05-06T09:09:09.080Z | 6 May 2022 09:09:09.080",
        "d MMMM yyyy HH:mm:ss.SSS a   | 2022-05-06T09:09:09.080Z | 6 May 2022 09:09:09.080 AM",
        // Quotes
        "yyyy-MM-dd'T'HH:mm:ss[.fff]  | 2022-12-16T09:09:09.080Z | 2022-12-16T09:09:09.080",
        "yyyy-MM-dd'T'HH:mm:ss[.fff]  | 2022-12-16T09:09:09Z     | 2022-12-16T09:09:09",
        "yyyy-MM-dd'T'HH:mm:ss[.fff]X | 2022-12-16T09:09:09.080Z | 2022-12-16T09:09:09.080Z",
        "d/M/yyyy H:mm:ss'.'SSS'Z'    | 2022-12-16T09:09:09.080Z | 16/12/2022 9:09:09.080Z",
        "h 'o''clock' ss.SSS a        | 2022-12-16T10:09:09.080Z | 10 o'clock 09.080 AM",
        "''d/M/yyyy H:mm:ss.ffffff''  | 2022-12-16T09:09:09.080Z | '16/12/2022 9:09:09.080000'",
        // Quoted pattern characters right after the fraction
        "HH:mm:ss.SSS'Std'            | 2022-12-16T09:09:09.080Z | 09:09:09.080Std",
        "HH:mm:ss.fff'of'             | 2022-12-16T09:09:09.080Z | 09:09:09.080of",
        "HH:mm:ss.SSS'[UTC]'          | 2022-12-16T09:09:09Z     | 09:09:09.000[UTC]",
        "HH:mm:ss[.fff]'Sek'          | 2022-12-16T09:09:09.080Z | 09:09:09.080Sek",
        "HH:mm:ss[.fff]'Sek'          | 2022-12-16T09:09:09Z     | 09:09:09Sek",
        // Quotes on both sides of the fraction
        "HH'h'[.fff]'Sek'             | 2022-12-16T09:09:09.080Z | 09h.080Sek",
        "HH'h'[.fff]'Sek'             | 2022-12-16T09:09:09Z     | 09hSek",
        "ss's'[ fff]'n' a             | 2022-12-16T09:09:09Z     | 09sn AM",
        "HH'h'SSS'Sek'                | 2022-12-16T09:09:09.080Z | 09h080Sek",
        "HH'h'''[.fff]'''Sek'         | 2022-12-16T09:09:09.080Z | 09h'.080'Sek",
        "HH'h'''[.fff]'''Sek'         | 2022-12-16T09:09:09Z     | 09h''Sek",
        "HH''[.fff]'Sek'              | 2022-12-16T09:09:09Z     | 09'Sek",
        "HH'h'[.fff]''                | 2022-12-16T09:09:09Z     | 09h'",
        "HH''[.fff]''                 | 2022-12-16T09:09:09Z     | 09''",
        // Brackets or another fraction after the fraction
        "HH:mm:ss.SSS [X]             | 2022-12-16T09:09:09Z     | 09:09:09.000 [Z]",
        "HH:mm:ss.SSS SSS             | 2022-12-16T09:09:09.080Z | 09:09:09.080 080",
        // Brackets without a fraction
        "[X]HH:mm:ss.SSS              | 2022-12-16T09:09:09.080Z | 09:09:09.080",
        "[X]HH:mm:ss.SSSSSSSSS        | 2022-12-16T09:09:09.080Z | 09:09:09.080000000",
        "[X]HH:mm:ss[.ffffff]         | 2022-12-16T09:09:09.080Z | 09:09:09.080000",
        "HH'h'[X]'m'ss.SSSSSS         | 2022-12-16T09:09:09.080Z | 09hm09.080000",
        "[X]HH:mm:ss [X] .SSSSSS      | 2022-12-16T09:09:09.080Z | 09:09:09 [Z] .080000",
        // Bracket that is not closed
        "yyyy-MM-dd HH:mm:ss [SSS     | 2022-12-16T09:09:09.080Z | 2022-12-16 09:09:09 [080",
        // Nothing before the fraction
        "SSS s                        | 2022-12-16T09:09:19.080Z | 080 19",
        // Same length as the pattern
        "yyyy-MM-dd HH:mm:ss.SSS      | 2022-12-16T09:09:09.080Z | 2022-12-16 09:09:09.080",
    })
    public void testFractionPosition(@NotNull String pattern, @NotNull String timestamp, @NotNull String expected) {
        ExtendedDateFormat format = createFormat(pattern, "UTC");

        assertEquals(expected, format.format(Timestamp.from(Instant.parse(timestamp))));
    }

    @Test
    public void testAppendToNonEmptyBuffer() {
        ExtendedDateFormat format = createFormat("d/M/yyyy H:mm:ss.SSS a", "UTC");
        StringBuffer buffer = new StringBuffer("Created at ");

        format.format(Timestamp.from(Instant.parse("2022-12-16T09:09:09.080Z")), buffer, new FieldPosition(0));

        assertEquals("Created at 16/12/2022 9:09:09.080 AM", buffer.toString());
    }

    @Test
    public void testChangedTimeZone() {
        ExtendedDateFormat format = createFormat("d/M/yyyy H:mm:ss.SSS Z", "UTC");
        Timestamp timestamp = Timestamp.from(Instant.parse("2022-12-09T23:09:09.080Z"));
        assertEquals("9/12/2022 23:09:09.080 +0000", format.format(timestamp));

        // Both the day and the hour get another length
        format.setTimeZone(TimeZone.getTimeZone("Asia/Tokyo"));

        assertEquals("10/12/2022 8:09:09.080 +0900", format.format(timestamp));
    }

    @Test
    public void testMarkerCharacterInPattern() {
        Timestamp timestamp = Timestamp.from(Instant.parse("2022-12-16T09:09:09.080Z"));

        assertEquals("9:09:09.080 \uFFFF AM", createFormat("H:mm:ss.SSS \uFFFF a", "UTC").format(timestamp));
        assertEquals("\uFFFF 9:09:09.080 AM", createFormat("'\uFFFF' H:mm:ss.SSS a", "UTC").format(timestamp));
    }

    @Test
    public void testMonthOnlyBeforeFraction() {
        // In Finnish a month has another form when it is the only field of a pattern
        Locale locale = Locale.forLanguageTag("fi-FI");
        ExtendedDateFormat format = new ExtendedDateFormat("MMMM .SSS yyyy", locale);
        format.setTimeZone(TimeZone.getTimeZone("UTC"));
        ExtendedDateFormat plainFormat = new ExtendedDateFormat("MMMM yyyy", locale);
        plainFormat.setTimeZone(TimeZone.getTimeZone("UTC"));

        Date date = new Date(80);

        assertEquals(plainFormat.format(date).replace(" ", " .080 "), format.format(date));
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "d/M/yyyy H:mm:ss.SSS",
        "dd MMMM yyyy HH:mm:ss.SSS",
        "yyyy-MM-dd'T'HH:mm:ss[.fff]"
    })
    public void testParseFormattedText(@NotNull String pattern) throws ParseException {
        ExtendedDateFormat format = createFormat(pattern, "UTC");
        Timestamp timestamp = Timestamp.from(Instant.parse("2022-12-16T09:09:09.080Z"));

        assertEquals(timestamp, format.parse(format.format(timestamp)));
    }

    @Test
    public void testParseWithoutFractionBetweenQuotes() throws ParseException {
        ExtendedDateFormat format = createFormat("yyyy-MM-dd HH'h'[.fff]'Sek'", "UTC");

        assertEquals(Date.from(Instant.parse("2022-12-16T09:00:00Z")), format.parse("2022-12-16 09hSek"));
    }

    @NotNull
    private static ExtendedDateFormat createFormat(@NotNull String pattern, @NotNull String timeZone) {
        ExtendedDateFormat format = new ExtendedDateFormat(pattern, Locale.US);
        format.setTimeZone(TimeZone.getTimeZone(timeZone));
        return format;
    }
}
