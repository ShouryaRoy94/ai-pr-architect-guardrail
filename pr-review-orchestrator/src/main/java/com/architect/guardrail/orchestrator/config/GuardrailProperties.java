package com.architect.guardrail.orchestrator.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "guardrail.github")
public record GuardrailProperties(
        String apiUrl,
        String token,
        String webhookSecret,
        boolean postComments
) {
}
