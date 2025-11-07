package com.tkachenya.weather;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class UtilTest {

    @Test
    void nullValue_returnsStars() {
        // null input → should return "***"
        assertEquals("***", Util.mask(null));
    }

    @Test
    void emptyString_returnsStars() {
        // empty string → should return "***"
        assertEquals("***", Util.mask(""));
    }

    @Test
    void shortKey_returnsStars() {
        // input shorter than minimum threshold → return "***"
        assertEquals("***", Util.mask("abc"));
        assertEquals("***", Util.mask("123456")); // exactly 6 chars → still too short
    }

    @Test
    void longKey_masksMiddle() {
        // masks the middle part of a long key
        assertEquals("abc***456", Util.mask("abcdef123456"));
        assertEquals("ope***key", Util.mask("openweatherkey"));
    }

    @Test
    void keyWithSpaces_trimmedBeforeMasking() {
        // leading and trailing spaces are trimmed before masking
        assertEquals("abc***456", Util.mask("  abcdef123456  "));
    }

    @Test
    void specialCharacters_preserved() {
        // special characters remain preserved while masking the middle section
        assertEquals("A1@***Z9#", Util.mask("A1@secretZ9#"));
    }
}
