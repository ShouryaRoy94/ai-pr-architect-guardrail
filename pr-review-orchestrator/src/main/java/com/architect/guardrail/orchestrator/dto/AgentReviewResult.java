package com.architect.guardrail.orchestrator.dto;

import java.util.List;

public record AgentReviewResult(
        String overallSummary,
        List<ReviewCommentDraft> comments,
        List<GeneratedTestDraft> generatedTests
) {
}
