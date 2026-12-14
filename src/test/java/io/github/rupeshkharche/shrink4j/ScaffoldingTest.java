package io.github.rupeshkharche.shrink4j;

import static org.junit.jupiter.api.Assertions.assertNotNull;

import org.junit.jupiter.api.Test;

/**
 * M0 scaffolding only. Proves JUnit 5 is wired and tests run. This is NOT a correctness test; real
 * round-trip / edge-case / reference tests start in M1. (A check that can't fail measures nothing.)
 */
class ScaffoldingTest {

    @Test
    void junitIsWired() {
        // Harness sanity, not proof of any project behavior.
        assertNotNull(System.getProperty("java.version"));
    }
}
