package com.architect.guardrail.orchestrator.dto;

public record ReviewCommentDraft(
        String filePath,
        Integer lineNumber,
        String severity,
        String category,
        String comment,
        String suggestedFix
) {
}
