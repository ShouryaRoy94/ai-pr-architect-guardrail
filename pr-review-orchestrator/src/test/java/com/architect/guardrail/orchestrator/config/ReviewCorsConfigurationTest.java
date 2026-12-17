package com.architect.guardrail.orchestrator.config;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;

class ReviewCorsConfigurationTest {

    @Test
    void parsesCommaSeparatedOriginsAndTrimsWhitespace() {
        assertArrayEquals(
                new String[]{"https://review.example.com", "http://localhost:4200"},
                ReviewCorsConfiguration.parseAllowedOrigins(
                        " https://review.example.com, http://localhost:4200 "
                )
        );
    }
}
