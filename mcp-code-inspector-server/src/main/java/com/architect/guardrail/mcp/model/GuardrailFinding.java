package com.architect.guardrail.mcp.model;

public record GuardrailFinding(
        String ruleId,
        String severity,
        int lineNumber,
        String message,
        String recommendation
) {
}
