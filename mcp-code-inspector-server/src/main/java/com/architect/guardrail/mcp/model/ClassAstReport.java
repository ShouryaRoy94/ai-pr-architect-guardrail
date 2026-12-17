package com.architect.guardrail.mcp.model;

import java.util.List;

public record ClassAstReport(
        String packageName,
        String className,
        boolean parsedSuccessfully,
        int fieldCount,
        int methodCount,
        int maxMethodComplexity,
        List<String> classAnnotations,
        List<String> methodSignatures,
        List<GuardrailFinding> findings
) {
}
