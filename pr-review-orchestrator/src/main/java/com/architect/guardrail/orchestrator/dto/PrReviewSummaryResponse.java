package com.architect.guardrail.orchestrator.dto;

import com.architect.guardrail.orchestrator.domain.ReviewStatus;

import java.time.Instant;
import java.util.List;

public record PrReviewSummaryResponse(
        Long id,
        String deliveryId,
        String repoFullName,
        int prNumber,
        String prTitle,
        String prUrl,
        String headSha,
        ReviewStatus status,
        String overallSummary,
        String errorMessage,
        Instant createdAt,
        Instant completedAt,
        List<FindingDto> findings
) {
    public record FindingDto(
            Long id,
            String filePath,
            Integer lineNumber,
            String severity,
            String category,
            String comment,
            String suggestedFix,
            String generatedTest
    ) {
    }
}
