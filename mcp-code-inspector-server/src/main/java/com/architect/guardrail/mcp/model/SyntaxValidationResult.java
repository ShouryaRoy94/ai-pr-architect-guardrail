package com.architect.guardrail.mcp.model;

import java.util.List;

public record SyntaxValidationResult(
        boolean validSyntax,
        List<String> problems
) {
}
