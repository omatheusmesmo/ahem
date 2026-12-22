package dev.omatheusmesmo.ahem.application.security.proxy;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

class ProtectedPathsTest {

    private final ProtectedPaths paths = new ProtectedPaths(List.of("/ui/*", "/oauth/authorize"));

    @Test
    void aPrefixCoversItselfAndEverythingBelow() {
        List.of("/ui", "/ui/", "/ui/login", "/ui/assets/ahem.css")
                .forEach(path -> assertTrue(paths.matches(path), path));
        List.of("/", "/uix", "/oauth/token", "/oauth/authorize/more", "/api/v1/info")
                .forEach(path -> assertFalse(paths.matches(path), path));
    }

    @Test
    void anotherSpellingOfAProtectedPathIsStillProtected() {
        List.of("/oauth/authorize/", "/oauth/authorize;x=1", "//oauth//authorize", "/ui;a/login")
                .forEach(path -> assertTrue(paths.matches(path), path));
    }
}
