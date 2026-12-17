package com.architect.guardrail.orchestrator.service;

import com.architect.guardrail.orchestrator.dto.AgentReviewResult;
import com.architect.guardrail.orchestrator.dto.GitHubPrFile;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.ToolCallbackProvider;
import org.springframework.beans.factory.ObjectProvider;

import java.net.http.HttpTimeoutException;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class CodeReviewAgentServiceTest {

    private ChatClient chatClient;
    private ToolCallback inspector;
    private CodeReviewAgentService service;

    @SuppressWarnings("unchecked")
    @BeforeEach
    void setUp() {
        chatClient = mock(ChatClient.class, RETURNS_DEEP_STUBS);
        inspector = mock(ToolCallback.class, RETURNS_DEEP_STUBS);
        when(inspector.getToolDefinition().name()).thenReturn("inspect_java_class_ast");

        ToolCallbackProvider callbackProvider = mock(ToolCallbackProvider.class);
        when(callbackProvider.getToolCallbacks()).thenReturn(new ToolCallback[] {inspector});
        ObjectProvider<ToolCallbackProvider> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(callbackProvider);

        service = new CodeReviewAgentService(chatClient, provider, new ObjectMapper());
    }

    @Test
    void retriesTransientMcpTimeout() {
        AgentReviewResult expected = new AgentReviewResult("review complete", List.of(), List.of());
        when(chatClient.prompt().user(anyString()).call().entity(AgentReviewResult.class))
                .thenReturn(expected);
        when(inspector.call(anyString()))
                .thenThrow(new RuntimeException(new HttpTimeoutException("MCP request timed out")))
                .thenReturn("AST report");

        AgentReviewResult actual = service.reviewPullRequest(
                "owner/repo",
                1,
                "title",
                List.of(new GitHubPrFile("One.java", "modified", 1, 0, "diff")),
                Map.of("One.java", "class One {}")
        );

        assertSame(expected, actual);
        verify(inspector, times(2)).call(anyString());
    }

    @Test
    void continuesReviewWhenOneFileInspectionFails() {
        AgentReviewResult expected = new AgentReviewResult("review complete", List.of(), List.of());
        when(chatClient.prompt().user(anyString()).call().entity(AgentReviewResult.class))
                .thenReturn(expected);
        AtomicInteger callCount = new AtomicInteger();
        when(inspector.call(anyString())).thenAnswer(invocation -> {
            if (callCount.getAndIncrement() == 0) {
                throw new IllegalStateException("MCP rejected this file");
            }
            return "AST report";
        });

        AgentReviewResult actual = service.reviewPullRequest(
                "owner/repo",
                1,
                "title",
                List.of(
                        new GitHubPrFile("One.java", "modified", 1, 0, "diff"),
                        new GitHubPrFile("Two.java", "modified", 1, 0, "diff")
                ),
                Map.of("One.java", "class One {}", "Two.java", "class Two {}")
        );

        assertSame(expected, actual);
        verify(inspector, times(2)).call(anyString());
    }
}
