package com.architect.guardrail.orchestrator.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.tool.ToolCallbackProvider;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class AgentConfiguration {

    private static final String SYSTEM_PROMPT = """
            You are a Principal Java & Spring Boot Architect reviewing Pull Requests.
            For Java files changed in the PR:
            1. Use available MCP tools (such as inspect_java_class_ast) to analyze code structure,
               dependency injection, Spring @Transactional usage, SOLID adherence, and complexity.
            2. Identify concrete bugs, security risks, and architectural/design-pattern improvements.
            3. Generate focused JUnit 5 + Mockito test drafts for new or modified logic, and call
               validate_junit5_test_syntax when available to verify syntax before returning them.
            4. Return ONLY valid JSON matching the requested schema, with no markdown fences.
            """;

    @Bean
    public ObjectMapper objectMapper() {
        ObjectMapper mapper = new ObjectMapper();
        mapper.findAndRegisterModules();
        mapper.disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
        return mapper;
    }

    @Bean
    public ChatClient prReviewChatClient(
            ChatClient.Builder chatClientBuilder,
            ObjectProvider<ToolCallbackProvider> mcpToolCallbackProvider
    ) {
        ChatClient.Builder builder = chatClientBuilder.defaultSystem(SYSTEM_PROMPT);
        ToolCallbackProvider provider = mcpToolCallbackProvider.getIfAvailable();
        if (provider != null) {
            builder.defaultTools(provider);
        }
        return builder.build();
    }
}