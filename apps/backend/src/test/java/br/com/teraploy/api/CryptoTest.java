package br.com.teraploy.api;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

import java.time.Instant;

class CryptoTest {
    @Test
    void rfc6238VectorAndReplayProtection() {
        String seed = "GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ";
        assertEquals("287082", Crypto.totp(seed, 1));
        assertEquals(1, Crypto.checkTotp(seed, "287082", 0, Instant.ofEpochSecond(59)));
        assertEquals(-1, Crypto.checkTotp(seed, "287082", 1, Instant.ofEpochSecond(59)));
    }

    @Test
    void ciphertextIsAuthenticatedAndBoundToAad() {
        Crypto crypto =
                new Crypto("https://painel.example.test", false, "12".repeat(32), "34".repeat(32));
        String encrypted = crypto.encrypt("env:project:KEY:1", "valor importante");
        assertEquals("valor importante", crypto.decrypt("env:project:KEY:1", encrypted));
        assertThrows(
                IllegalStateException.class,
                () -> crypto.decrypt("env:project:OTHER:1", encrypted));
        assertNotEquals(encrypted, crypto.encrypt("env:project:KEY:1", "valor importante"));
    }
}
