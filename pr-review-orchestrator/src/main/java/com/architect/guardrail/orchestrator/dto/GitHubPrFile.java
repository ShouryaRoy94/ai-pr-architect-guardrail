package com.architect.guardrail.orchestrator.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public record GitHubPrFile(
        String filename,
        String status,
        int additions,
        int deletions,
        String patch
) {
}
