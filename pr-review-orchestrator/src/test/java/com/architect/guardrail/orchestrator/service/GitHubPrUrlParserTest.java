package com.architect.guardrail.orchestrator.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class GitHubPrUrlParserTest {

    private final GitHubPrUrlParser parser = new GitHubPrUrlParser();

    @Test
    void parsesPullRequestWithSuffixAndQuery() {
        GitHubPrUrlParser.ParsedPrReference parsed = parser.parse(
                "https://github.com/acme/payments/pull/42/files?view=diff"
        );

        assertEquals("acme", parsed.owner());
        assertEquals("payments", parsed.repo());
        assertEquals("acme/payments", parsed.repoFullName());
        assertEquals(42, parsed.prNumber());
        assertEquals("https://github.com/acme/payments/pull/42", parsed.canonicalUrl());
    }

    @Test
    void rejectsNonGithubAndNonHttpsUrls() {
        assertThrows(IllegalArgumentException.class,
                () -> parser.parse("http://github.com/acme/payments/pull/42"));
        assertThrows(IllegalArgumentException.class,
                () -> parser.parse("https://example.com/acme/payments/pull/42"));
        assertThrows(IllegalArgumentException.class,
                () -> parser.parse("https://github.com/acme/payments/issues/42"));
    }

    @Test
    void rejectsBlankAndOutOfRangePullRequestNumbers() {
        assertThrows(IllegalArgumentException.class, () -> parser.parse("  "));
        assertThrows(IllegalArgumentException.class,
                () -> parser.parse("https://github.com/acme/payments/pull/999999999999999"));
    }
}
