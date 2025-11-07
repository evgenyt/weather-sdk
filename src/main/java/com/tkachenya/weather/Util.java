package com.tkachenya.weather;

/**
 * Utility class containing small reusable helper methods used across the SDK.
 * <p>
 * This class is <b>not</b> intended for public extension or instantiation —
 * all methods are static and side-effect free.
 */
public final class Util {

    private Util() {
        // prevent instantiation
    }

    /**
     * Masks sensitive strings such as API keys for safe logging.
     * <p>
     * This method ensures that only the first 3 and last 3 characters
     * of the string remain visible. The middle portion is replaced with {@code "***"}.
     * <p>
     * Examples:
     * <pre>
     * mask("abcdef123456") → "abc***456"
     * mask("abc123")       → "***"
     * mask(null)           → "***"
     * </pre>
     *
     * @param key the original string (for example, an API key)
     * @return a masked version suitable for logs, or {@code "***"} if the string
     *         is {@code null}, empty, or shorter than 7 characters
     */
    public static String mask(String key) {
        if (key == null) {
            return "***";
        }
        String trimmed = key.trim();
        if (trimmed.length() <= 6) {
            return "***";
        }
        return trimmed.substring(0, 3) + "***" + trimmed.substring(trimmed.length() - 3);
    }
}
