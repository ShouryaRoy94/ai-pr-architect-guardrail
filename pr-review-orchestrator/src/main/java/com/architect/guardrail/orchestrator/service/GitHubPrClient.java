package com.architect.guardrail.orchestrator.service;

import com.architect.guardrail.orchestrator.config.GuardrailProperties;
import com.architect.guardrail.orchestrator.dto.GitHubPrFile;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriBuilder;

import java.util.function.Function;
import java.util.List;
import java.util.Map;

@Service
public class GitHubPrClient {

    private final RestClient restClient;
    private final GuardrailProperties properties;

    public GitHubPrClient(GuardrailProperties properties) {
        this.properties = properties;
        RestClient.Builder builder = RestClient.builder()
                .baseUrl(properties.apiUrl())
                .defaultHeader(HttpHeaders.ACCEPT, "application/vnd.github+json")
                .defaultHeader(HttpHeaders.USER_AGENT, "ai-pr-architect-guardrail/1.0")
                .defaultHeader("X-GitHub-Api-Version", "2022-11-28");

        if (properties.token() != null && !properties.token().isBlank()) {
            builder.defaultHeader(
                    HttpHeaders.AUTHORIZATION,
                    "Bearer " + properties.token().trim()
            );
        }
        this.restClient = builder.build();
    }

    public PullRequestDetails getPullRequest(String repoFullName, int prNumber) {
        String[] repository = splitRepositoryName(repoFullName);
        PullRequestDetails details = restClient.get()
                .uri("/repos/{owner}/{repo}/pulls/{prNumber}",
                        repository[0], repository[1], prNumber)
                .retrieve()
                .body(PullRequestDetails.class);

        if (details == null) {
            throw new IllegalStateException(
                    "GitHub returned empty pull request metadata for "
                            + repoFullName + "#" + prNumber
            );
        }
        return details;
    }

    public List<GitHubPrFile> getPullRequestFiles(String repoFullName, int prNumber) {
        String[] repository = splitRepositoryName(repoFullName);
        List<GitHubPrFile> files = restClient.get()
                .uri("/repos/{owner}/{repo}/pulls/{prNumber}/files?per_page=100",
                        repository[0], repository[1], prNumber)
                .retrieve()
                .body(new ParameterizedTypeReference<>() {
                });
        return files != null ? files : List.of();
    }

    public String getFileContentAtRef(String repoFullName, String filePath, String ref) {
        if (ref == null || ref.isBlank()) {
            return null;
        }
        String[] repository = splitRepositoryName(repoFullName);
        Function<UriBuilder, java.net.URI> uri = builder -> builder
                .pathSegment("repos", repository[0], repository[1], "contents")
                .path("/" + filePath)
                .queryParam("ref", ref)
                .build();
        return restClient.get()
                .uri(uri)
                .accept(MediaType.valueOf("application/vnd.github.raw+json"))
                .retrieve()
                .body(String.class);
    }

    public void postIssueComment(
            String repoFullName,
            int prNumber,
            String markdownBody,
            Boolean postCommentsOverride
    ) {
        boolean shouldPost = postCommentsOverride != null
                ? postCommentsOverride
                : properties.postComments();
        if (!shouldPost) {
            return;
        }
        if (properties.token() == null || properties.token().isBlank()) {
            throw new IllegalStateException(
                    "Cannot post GitHub comment because GITHUB_TOKEN is not configured."
            );
        }
        String[] repository = splitRepositoryName(repoFullName);
        restClient.post()
                .uri("/repos/{owner}/{repo}/issues/{prNumber}/comments",
                        repository[0], repository[1], prNumber)
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("body", markdownBody))
                .retrieve()
                .toBodilessEntity();
    }

    private String[] splitRepositoryName(String repoFullName) {
        if (repoFullName == null || !repoFullName.matches("[^/]+/[^/]+")) {
            throw new IllegalArgumentException("Invalid GitHub repository name: " + repoFullName);
        }
        return repoFullName.split("/", 2);
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record PullRequestDetails(
            int number,
            String title,
            @JsonProperty("html_url") String htmlUrl,
            Head head
    ) {
        @JsonIgnoreProperties(ignoreUnknown = true)
        public record Head(String sha) {
        }
    }
}
