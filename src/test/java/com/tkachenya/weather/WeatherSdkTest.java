package com.tkachenya.weather;

import org.junit.jupiter.api.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Unit tests for {@link WeatherSdk}.
 */
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class WeatherSdkTest {

    private static final String KEY = "TEST_KEY";

    @AfterEach
    void cleanup() {
        // Try to delete the client if it exists (ignore exceptions)
        try {
            WeatherSdk.delete(KEY);
        } catch (Exception ignored) {}
    }

    @Test
    @Order(1)
    void get_sameKeySameMode_returnsSameInstance_and_trimsKey() {
        WeatherClient c1 = WeatherSdk.get("  " + KEY + "  ", WeatherMode.ON_DEMAND);
        WeatherClient c2 = WeatherSdk.get(KEY, WeatherMode.ON_DEMAND);

        assertSame(c1, c2, "Registry must return the same instance for the same API key and mode");
        assertEquals(WeatherMode.ON_DEMAND, c1.getMode());
    }

    @Test
    @Order(2)
    void get_sameKeyDifferentMode_throwsIllegalState() {
        WeatherClient c1 = WeatherSdk.get(KEY, WeatherMode.ON_DEMAND);
        assertEquals(WeatherMode.ON_DEMAND, c1.getMode());

        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> WeatherSdk.get(KEY, WeatherMode.POLLING),
                "Same API key cannot operate in a different mode simultaneously");
        assertTrue(ex.getMessage().toLowerCase().contains("exists"),
                "Error message should hint about existing client");
    }

    @Test
    @Order(3)
    void delete_then_getWithDifferentMode_succeeds() {
        WeatherClient c1 = WeatherSdk.get(KEY, WeatherMode.ON_DEMAND);
        assertNotNull(c1);

        WeatherSdk.delete(KEY);

        WeatherClient c2 = assertDoesNotThrow(() -> WeatherSdk.get(KEY, WeatherMode.POLLING));
        assertNotNull(c2);
        assertEquals(WeatherMode.POLLING, c2.getMode());
    }

    @Test
    @Order(4)
    void get_nullsAndBlanks_validation() {
        // null apiKey
        assertThrows(NullPointerException.class, () -> WeatherSdk.get(null, WeatherMode.ON_DEMAND));
        // blank apiKey
        assertThrows(IllegalArgumentException.class, () -> WeatherSdk.get("   ", WeatherMode.ON_DEMAND));
        // null mode
        assertThrows(NullPointerException.class, () -> WeatherSdk.get(KEY, null));
    }

    @Test
    @Order(5)
    void delete_nullsAndBlanks_validation() {
        assertThrows(NullPointerException.class, () -> WeatherSdk.delete(null));
        assertThrows(IllegalArgumentException.class, () -> WeatherSdk.delete("   "));
    }

    @Test
    @Order(6)
    void delete_nonexistent_isNoop() {
        // Should not throw any exceptions
        assertDoesNotThrow(() -> WeatherSdk.delete(KEY));
    }

    @Test
    @Order(99) // last test in the class
    void shutdown_closesSdk_and_preventsFurtherGet() {
        // Create a client, then shut down the SDK
        WeatherClient c1 = WeatherSdk.get(KEY, WeatherMode.ON_DEMAND);
        assertNotNull(c1);

        WeatherSdk.shutdown();

        // After shutdown, any get() call should fail
        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> WeatherSdk.get(KEY, WeatherMode.ON_DEMAND));
        assertTrue(ex.getMessage().toLowerCase().contains("closed"));
    }
}
