package com.architect.guardrail.orchestrator.service;

import org.springframework.stereotype.Component;

import java.net.URI;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Component
public class GitHubPrUrlParser {

    private static final Pattern PR_PATH_PATTERN =
            Pattern.compile("^/([^/]+)/([^/]+)/pull/(\\d+)(?:/.*)?$");

    public ParsedPrReference parse(String rawUrl) {
        if (rawUrl == null || rawUrl.isBlank()) {
            throw new IllegalArgumentException("Pull Request URL must not be blank.");
        }

        URI uri;
        try {
            uri = URI.create(rawUrl.trim());
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException(
                    "Invalid Pull Request URL format: " + rawUrl,
                    exception
            );
        }

        String host = uri.getHost();
        if (!"https".equalsIgnoreCase(uri.getScheme())
                || host == null
                || (!host.equalsIgnoreCase("github.com")
                && !host.equalsIgnoreCase("www.github.com"))
                || uri.getUserInfo() != null
                || (uri.getPort() != -1 && uri.getPort() != 443)) {
            throw new IllegalArgumentException(
                    "Only HTTPS github.com Pull Request URLs are supported: " + rawUrl
            );
        }

        String path = uri.getPath() != null
                ? uri.getPath().replaceAll("/+$", "")
                : "";
        Matcher matcher = PR_PATH_PATTERN.matcher(path);
        if (!matcher.matches()) {
            throw new IllegalArgumentException(
                    "Expected URL format https://github.com/<owner>/<repo>/pull/<number>, got: "
                            + rawUrl
            );
        }

        int prNumber;
        try {
            prNumber = Integer.parseInt(matcher.group(3));
        } catch (NumberFormatException exception) {
            throw new IllegalArgumentException("Pull Request number is out of range.", exception);
        }
        if (prNumber < 1) {
            throw new IllegalArgumentException("Pull Request number must be positive.");
        }

        String owner = matcher.group(1);
        String repo = matcher.group(2);
        String canonicalUrl = "https://github.com/" + owner + "/" + repo
                + "/pull/" + prNumber;

        return new ParsedPrReference(
                owner,
                repo,
                owner + "/" + repo,
                prNumber,
                canonicalUrl
        );
    }

    public record ParsedPrReference(
            String owner,
            String repo,
            String repoFullName,
            int prNumber,
            String canonicalUrl
    ) {
    }
}
