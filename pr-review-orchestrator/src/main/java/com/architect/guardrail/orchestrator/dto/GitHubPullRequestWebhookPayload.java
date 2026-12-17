package com.architect.guardrail.orchestrator.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

@JsonIgnoreProperties(ignoreUnknown = true)
public record GitHubPullRequestWebhookPayload(
        String action,
        @JsonProperty("pull_request") PullRequestInfo pullRequest,
        RepositoryInfo repository
) {
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record PullRequestInfo(
            int number,
            String title,
            @JsonProperty("html_url") String htmlUrl,
            HeadRef head
    ) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record HeadRef(String sha) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record RepositoryInfo(@JsonProperty("full_name") String fullName) {
    }
}
