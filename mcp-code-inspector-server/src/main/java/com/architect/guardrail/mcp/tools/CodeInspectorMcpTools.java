package com.architect.guardrail.mcp.tools;

import com.architect.guardrail.mcp.model.ClassAstReport;
import com.architect.guardrail.mcp.model.SyntaxValidationResult;
import com.architect.guardrail.mcp.service.JavaAstAnalyzerService;
import com.architect.guardrail.mcp.service.JavaTestSyntaxValidatorService;
import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.McpToolParam;
import org.springframework.stereotype.Component;

@Component
public class CodeInspectorMcpTools {

    private final JavaAstAnalyzerService astAnalyzerService;
    private final JavaTestSyntaxValidatorService testSyntaxValidatorService;

    public CodeInspectorMcpTools(
            JavaAstAnalyzerService astAnalyzerService,
            JavaTestSyntaxValidatorService testSyntaxValidatorService
    ) {
        this.astAnalyzerService = astAnalyzerService;
        this.testSyntaxValidatorService = testSyntaxValidatorService;
    }

    @McpTool(
            name = "inspect_java_class_ast",
            description = "Parses a Java 21 source file into an AST and reports class metadata, method signatures, cyclomatic complexity, and Spring/SOLID guardrail findings."
    )
    public ClassAstReport inspectJavaClassAst(
            @McpToolParam(description = "Source file name for context, e.g. OrderService.java") String fileName,
            @McpToolParam(description = "Complete Java source code to analyze") String javaSource
    ) {
        return astAnalyzerService.analyzeSource(fileName, javaSource);
    }

    @McpTool(
            name = "validate_junit5_test_syntax",
            description = "Checks whether generated JUnit 5 / Mockito test source code has valid Java 21 syntax before returning it."
    )
    public SyntaxValidationResult validateJunit5TestSyntax(
            @McpToolParam(description = "Generated Java test class source code") String testSource
    ) {
        return testSyntaxValidatorService.validateTestSource(testSource);
    }
}
