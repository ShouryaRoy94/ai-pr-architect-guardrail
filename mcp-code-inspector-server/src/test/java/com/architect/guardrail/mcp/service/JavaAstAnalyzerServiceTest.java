package com.architect.guardrail.mcp.service;

import com.architect.guardrail.mcp.model.ClassAstReport;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JavaAstAnalyzerServiceTest {

    private final JavaAstAnalyzerService analyzer = new JavaAstAnalyzerService();

    @Test
    void detectsFieldInjectionAndPrivateTransactional() {
        String sample = """
                package com.example.billing;

                import org.springframework.beans.factory.annotation.Autowired;
                import org.springframework.stereotype.Service;
                import org.springframework.transaction.annotation.Transactional;

                @Service
                public class BillingService {

                    @Autowired
                    private PaymentGateway paymentGateway;

                    @Transactional
                    private void internalCharge() {
                    }
                }
                """;

        ClassAstReport report = analyzer.analyzeSource("BillingService.java", sample);

        assertTrue(report.parsedSuccessfully());
        assertEquals("BillingService", report.className());
        assertEquals(1, report.fieldCount());
        assertEquals(1, report.methodCount());
        assertTrue(report.findings().stream()
                .anyMatch(finding -> finding.ruleId().equals("SPRING_FIELD_INJECTION")));
        assertTrue(report.findings().stream()
                .anyMatch(finding -> finding.ruleId().equals("SPRING_TRANSACTIONAL_VISIBILITY")));
    }
}
