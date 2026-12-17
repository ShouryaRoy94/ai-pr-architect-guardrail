package com.architect.guardrail.mcp.service;

import com.architect.guardrail.mcp.model.ClassAstReport;
import com.architect.guardrail.mcp.model.GuardrailFinding;
import com.github.javaparser.JavaParser;
import com.github.javaparser.ParseResult;
import com.github.javaparser.ParserConfiguration;
import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.Node;
import com.github.javaparser.ast.body.ClassOrInterfaceDeclaration;
import com.github.javaparser.ast.body.FieldDeclaration;
import com.github.javaparser.ast.body.MethodDeclaration;
import com.github.javaparser.ast.expr.AnnotationExpr;
import com.github.javaparser.ast.expr.ConditionalExpr;
import com.github.javaparser.ast.expr.SwitchExpr;
import com.github.javaparser.ast.stmt.CatchClause;
import com.github.javaparser.ast.stmt.ForEachStmt;
import com.github.javaparser.ast.stmt.ForStmt;
import com.github.javaparser.ast.stmt.IfStmt;
import com.github.javaparser.ast.stmt.SwitchStmt;
import com.github.javaparser.ast.stmt.WhileStmt;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

@Service
public class JavaAstAnalyzerService {

    private static final int MAX_RECOMMENDED_FIELDS = 8;
    private static final int MAX_RECOMMENDED_COMPLEXITY = 10;

    private final JavaParser javaParser;

    public JavaAstAnalyzerService() {
        ParserConfiguration config = new ParserConfiguration()
                .setLanguageLevel(ParserConfiguration.LanguageLevel.JAVA_21);
        this.javaParser = new JavaParser(config);
    }

    public ClassAstReport analyzeSource(String virtualFileName, String javaSource) {
        if (javaSource == null || javaSource.isBlank()) {
            return new ClassAstReport(
                    "",
                    virtualFileName,
                    false,
                    0,
                    0,
                    0,
                    List.of(),
                    List.of(),
                    List.of(new GuardrailFinding(
                            "EMPTY_SOURCE",
                            "HIGH",
                            1,
                            "Java source content was empty.",
                            "Provide non-empty Java source code to inspect."
                    ))
            );
        }

        ParseResult<CompilationUnit> result = javaParser.parse(javaSource);
        if (!result.isSuccessful() || result.getResult().isEmpty()) {
            List<GuardrailFinding> parseErrors = result.getProblems().stream()
                    .map(problem -> new GuardrailFinding(
                            "SYNTAX_ERROR",
                            "CRITICAL",
                            problem.getLocation()
                                    .flatMap(location -> location.getBegin().getRange())
                                    .map(range -> range.begin.line)
                                    .orElse(1),
                            problem.getMessage(),
                            "Fix Java syntax errors before running architectural checks."
                    ))
                    .toList();

            return new ClassAstReport(
                    "",
                    virtualFileName,
                    false,
                    0,
                    0,
                    0,
                    List.of(),
                    List.of(),
                    parseErrors
            );
        }

        CompilationUnit compilationUnit = result.getResult().get();
        String packageName = compilationUnit.getPackageDeclaration()
                .map(packageDeclaration -> packageDeclaration.getNameAsString())
                .orElse("");

        List<GuardrailFinding> findings = new ArrayList<>();
        List<String> classAnnotations = new ArrayList<>();
        List<String> methodSignatures = new ArrayList<>();
        int totalFields = 0;
        int totalMethods = 0;
        int maxComplexity = 1;

        Optional<ClassOrInterfaceDeclaration> primaryClass =
                compilationUnit.findFirst(ClassOrInterfaceDeclaration.class);
        String className = primaryClass
                .map(ClassOrInterfaceDeclaration::getNameAsString)
                .orElse(virtualFileName);

        if (primaryClass.isPresent()) {
            ClassOrInterfaceDeclaration clazz = primaryClass.get();
            clazz.getAnnotations().forEach(annotation ->
                    classAnnotations.add(annotation.getNameAsString()));

            List<FieldDeclaration> fields = clazz.getFields();
            totalFields = fields.size();
            inspectFields(fields, findings);

            if (totalFields > MAX_RECOMMENDED_FIELDS) {
                int line = clazz.getBegin().map(position -> position.line).orElse(1);
                findings.add(new GuardrailFinding(
                        "SRP_HIGH_DEPENDENCY_COUNT",
                        "MEDIUM",
                        line,
                        "Class '%s' declares %d fields (threshold: %d)."
                                .formatted(className, totalFields, MAX_RECOMMENDED_FIELDS),
                        "Consider splitting responsibilities into focused collaborating services or value objects."
                ));
            }
        }

        for (MethodDeclaration method : compilationUnit.findAll(MethodDeclaration.class)) {
            totalMethods++;
            methodSignatures.add(method.getDeclarationAsString(false, false, true));

            int complexity = calculateCyclomaticComplexity(method);
            maxComplexity = Math.max(maxComplexity, complexity);
            inspectMethod(method, complexity, findings);
        }

        return new ClassAstReport(
                packageName,
                className,
                true,
                totalFields,
                totalMethods,
                maxComplexity,
                classAnnotations,
                methodSignatures,
                findings
        );
    }

    private void inspectFields(List<FieldDeclaration> fields, List<GuardrailFinding> findings) {
        for (FieldDeclaration field : fields) {
            boolean hasAutowired = field.getAnnotations().stream()
                    .map(AnnotationExpr::getNameAsString)
                    .anyMatch(name -> name.equals("Autowired") || name.equals("Inject"));

            if (hasAutowired) {
                int line = field.getBegin().map(position -> position.line).orElse(1);
                findings.add(new GuardrailFinding(
                        "SPRING_FIELD_INJECTION",
                        "HIGH",
                        line,
                        "Field injection detected on '%s'."
                                .formatted(field.getVariable(0).getNameAsString()),
                        "Use constructor injection with private final fields."
                ));
            }
        }
    }

    private void inspectMethod(
            MethodDeclaration method,
            int complexity,
            List<GuardrailFinding> findings
    ) {
        int line = method.getBegin().map(position -> position.line).orElse(1);
        boolean hasTransactional = method.getAnnotations().stream()
                .map(AnnotationExpr::getNameAsString)
                .anyMatch(name -> name.equals("Transactional"));

        if (hasTransactional && (method.isPrivate() || !method.isPublic())) {
            findings.add(new GuardrailFinding(
                    "SPRING_TRANSACTIONAL_VISIBILITY",
                    "HIGH",
                    line,
                    "@Transactional on non-public/private method '%s' will not be proxied by Spring AOP."
                            .formatted(method.getNameAsString()),
                    "Make @Transactional methods public or move transactional logic to a public bean method."
            ));
        }

        if (complexity > MAX_RECOMMENDED_COMPLEXITY) {
            findings.add(new GuardrailFinding(
                    "HIGH_CYCLOMATIC_COMPLEXITY",
                    "MEDIUM",
                    line,
                    "Method '%s' has estimated cyclomatic complexity %d (threshold: %d)."
                            .formatted(method.getNameAsString(), complexity, MAX_RECOMMENDED_COMPLEXITY),
                    "Extract conditional branches or strategy handlers to improve readability and testability."
            ));
        }
    }

    private int calculateCyclomaticComplexity(MethodDeclaration method) {
        int decisionPoints = 0;
        for (Node node : method.findAll(Node.class)) {
            if (node instanceof IfStmt
                    || node instanceof ForStmt
                    || node instanceof ForEachStmt
                    || node instanceof WhileStmt
                    || node instanceof ConditionalExpr
                    || node instanceof CatchClause
                    || node instanceof SwitchStmt
                    || node instanceof SwitchExpr) {
                decisionPoints++;
            }
        }
        return 1 + decisionPoints;
    }
}
