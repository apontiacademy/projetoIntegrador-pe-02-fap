package br.com.terabits.backend_terabits.security;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class InputSanitizerTest {

    private final InputSanitizer sanitizer = new InputSanitizer();

    @Test
    void deveAceitarSlugsValidos() {
        assertEquals("minha-app-01", sanitizer.sanitizeSlug("minha-app-01"));
        assertEquals("api", sanitizer.sanitizeSlug("api"));
    }

    @Test
    void deveRejeitarSlugComCommandInjection() {
        assertThrows(IllegalArgumentException.class, () -> sanitizer.sanitizeSlug("app; rm -rf /"));
        assertThrows(IllegalArgumentException.class, () -> sanitizer.sanitizeSlug("app$(whoami)"));
        assertThrows(IllegalArgumentException.class, () -> sanitizer.sanitizeSlug("-inicia-com-hifen"));
    }

    @Test
    void deveValidarChavesDeVariaveisDeAmbiente() {
        assertEquals("DATABASE_URL", sanitizer.sanitizeEnvKey("DATABASE_URL"));
        assertThrows(IllegalArgumentException.class, () -> sanitizer.sanitizeEnvKey("1INVALID_KEY"));
        assertThrows(IllegalArgumentException.class, () -> sanitizer.sanitizeEnvKey("KEY;echo 1"));
    }

    @Test
    void deveValidarReferenciasGitETagsDocker() {
        assertEquals("feature/login-jwt", sanitizer.sanitizeGitRef("feature/login-jwt"));
        assertThrows(IllegalArgumentException.class, () -> sanitizer.sanitizeGitRef("main && ls"));

        assertEquals("ghcr.io/user/repo:a1b2c3d", sanitizer.sanitizeImageTag("ghcr.io/user/repo:a1b2c3d"));
        assertThrows(IllegalArgumentException.class, () -> sanitizer.sanitizeImageTag("nginx:latest; id"));
    }
}