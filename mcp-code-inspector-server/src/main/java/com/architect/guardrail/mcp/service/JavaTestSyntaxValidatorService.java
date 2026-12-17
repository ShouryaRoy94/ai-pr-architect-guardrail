package com.architect.guardrail.mcp.service;

import com.architect.guardrail.mcp.model.SyntaxValidationResult;
import com.github.javaparser.JavaParser;
import com.github.javaparser.ParseResult;
import com.github.javaparser.ParserConfiguration;
import com.github.javaparser.ast.CompilationUnit;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class JavaTestSyntaxValidatorService {

    private final JavaParser javaParser;

    public JavaTestSyntaxValidatorService() {
        ParserConfiguration config = new ParserConfiguration()
                .setLanguageLevel(ParserConfiguration.LanguageLevel.JAVA_21);
        this.javaParser = new JavaParser(config);
    }

    public SyntaxValidationResult validateTestSource(String testJavaSource) {
        if (testJavaSource == null || testJavaSource.isBlank()) {
            return new SyntaxValidationResult(false, List.of("Generated test source is blank."));
        }

        ParseResult<CompilationUnit> result = javaParser.parse(testJavaSource);
        if (result.isSuccessful() && result.getResult().isPresent()) {
            return new SyntaxValidationResult(true, List.of());
        }

        List<String> errors = result.getProblems().stream()
                .map(problem -> problem.getLocation()
                        .flatMap(location -> location.getBegin().getRange())
                        .map(range -> "Line " + range.begin.line + ": ")
                        .orElse("") + problem.getMessage())
                .toList();

        return new SyntaxValidationResult(false, errors);
    }
}
