package com.architect.guardrail.orchestrator.service;

import com.architect.guardrail.orchestrator.dto.AgentReviewResult;
import com.architect.guardrail.orchestrator.dto.GitHubPrFile;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.ToolCallbackProvider;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.net.ConnectException;
import java.net.http.HttpTimeoutException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeoutException;
import java.util.stream.Collectors;

@Service
public class CodeReviewAgentService {

    private static final Logger logger = LoggerFactory.getLogger(CodeReviewAgentService.class);
    private static final int MAX_FILES_IN_PROMPT = 10;
    private static final int MAX_PATCH_CHARACTERS = 2_000;
    private static final int MAX_SOURCE_PROMPT_CHARACTERS = 30_000;
    private static final int MAX_MCP_CALL_ATTEMPTS = 3;
    private static final long MCP_RETRY_DELAY_MILLIS = 1_000L;

    private final ChatClient prReviewChatClient;
    private final ObjectProvider<ToolCallbackProvider> mcpToolCallbackProvider;
    private final ObjectMapper objectMapper;

    public CodeReviewAgentService(
            ChatClient prReviewChatClient,
            ObjectProvider<ToolCallbackProvider> mcpToolCallbackProvider,
            ObjectMapper objectMapper
    ) {
        this.prReviewChatClient = prReviewChatClient;
        this.mcpToolCallbackProvider = mcpToolCallbackProvider;
        this.objectMapper = objectMapper;
    }

    public AgentReviewResult reviewPullRequest(
            String repoFullName,
            int prNumber,
            String prTitle,
            List<GitHubPrFile> files,
            Map<String, String> sourceByFile
    ) {
        Map<String, String> astReports = inspectSourcesWithMcp(sourceByFile);
        int[] sourceCharacters = {0};
        List<GitHubPrFile> contextFiles = new ArrayList<>(
                files.stream().limit(MAX_FILES_IN_PROMPT).toList()
        );
        for (GitHubPrFile file : files) {
            if (contextFiles.size() >= MAX_FILES_IN_PROMPT + sourceByFile.size()) {
                break;
            }
            if (file.filename() != null
                    && sourceByFile.containsKey(file.filename())
                    && contextFiles.stream()
                            .noneMatch(existing -> file.filename().equals(existing.filename()))) {
                contextFiles.add(file);
            }
        }

        String filesContext = contextFiles.stream()
                .map(file -> """
                        --- FILE: %s (status: %s, +%d/-%d) ---
                        DIFF:
                        %s
                        %s
                        %s
                        """.formatted(
                        file.filename(),
                        file.status(),
                        file.additions(),
                        file.deletions(),
                        limit(file.patch(), MAX_PATCH_CHARACTERS),
                        formatSource(file.filename(), sourceByFile.get(file.filename()), sourceCharacters),
                        astReports.containsKey(file.filename())
                                ? "--- MCP AST ANALYSIS ---\n" + astReports.get(file.filename())
                                : ""
                ))
                .collect(Collectors.joining("\n\n"));

        String userPrompt = """
                Review Pull Request #%d in repository %s.
                Title: %s

                Changed files, live diffs, source excerpts, and deterministic MCP AST analyses:
                %s

                Review only the supplied live GitHub PR metadata, changed-file diffs, and source.
                Java source shown with an MCP AST report was fully inspected by the MCP server.
                Files without an MCP AST ANALYSIS block were not AST-inspected; review their
                supplied diffs and source without claiming MCP validation.
                Do not invent file contents or findings. Use validate_junit5_test_syntax for each
                generated JUnit 5 test before returning structured AgentReviewResult JSON with
                overallSummary, comments, and generatedTests.
                """.formatted(
                prNumber,
                repoFullName,
                prTitle != null ? prTitle : "",
                filesContext
        );

        return prReviewChatClient.prompt()
                .user(userPrompt)
                .call()
                .entity(AgentReviewResult.class);
    }

    private Map<String, String> inspectSourcesWithMcp(Map<String, String> sourceByFile) {
        if (sourceByFile.isEmpty()) {
            return Map.of();
        }

        ToolCallbackProvider provider = mcpToolCallbackProvider.getIfAvailable();
        if (provider == null) {
            throw new IllegalStateException(
                    "MCP tool provider is unavailable; Java source was not AST-inspected."
            );
        }
        ToolCallback inspector = List.of(provider.getToolCallbacks()).stream()
                .filter(callback -> callback.getToolDefinition().name()
                        .equals("inspect_java_class_ast"))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException(
                        "MCP tool inspect_java_class_ast is not registered."
                ));

        Map<String, String> reports = new LinkedHashMap<>();
        for (Map.Entry<String, String> entry : sourceByFile.entrySet()) {
            String fileName = entry.getKey();
            String source = entry.getValue();
            if (source == null || source.isBlank()) {
                continue;
            }

            String input;
            try {
                input = objectMapper.writeValueAsString(Map.of(
                        "fileName", fileName,
                        "javaSource", source
                ));
            } catch (JsonProcessingException exception) {
                throw new IllegalStateException(
                        "Could not prepare Java source for MCP AST inspection: " + fileName,
                        exception
                );
            }

            String report = callInspectorWithRetry(inspector, fileName, input);
            if (report != null && !report.isBlank()) {
                reports.put(fileName, report);
            }
        }
        return reports;
    }

    private String callInspectorWithRetry(ToolCallback inspector, String fileName, String input) {
        for (int attempt = 1; attempt <= MAX_MCP_CALL_ATTEMPTS; attempt++) {
            try {
                return inspector.call(input);
            } catch (RuntimeException exception) {
                boolean retryable = isRetryableTransportFailure(exception);
                if (!retryable || attempt == MAX_MCP_CALL_ATTEMPTS) {
                    logger.warn(
                            "Skipping MCP AST report for {} after {} attempt(s); retryable={}",
                            fileName,
                            attempt,
                            retryable,
                            exception
                    );
                    return null;
                }

                logger.warn(
                        "MCP AST inspection attempt {}/{} failed for {}; retrying",
                        attempt,
                        MAX_MCP_CALL_ATTEMPTS,
                        fileName,
                        exception
                );
                try {
                    Thread.sleep(MCP_RETRY_DELAY_MILLIS * attempt);
                } catch (InterruptedException interruptedException) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException(
                            "Interrupted while retrying MCP AST inspection for " + fileName,
                            interruptedException
                    );
                }
            }
        }
        return null;
    }

    private boolean isRetryableTransportFailure(Throwable exception) {
        for (Throwable cause = exception; cause != null; cause = cause.getCause()) {
            if (cause instanceof HttpTimeoutException
                    || cause instanceof TimeoutException
                    || cause instanceof ConnectException
                    || cause instanceof IOException) {
                return true;
            }
        }
        return false;
    }

    private String formatSource(String fileName, String source, int[] sourceCharacters) {
        if (source == null || source.isBlank()
                || sourceCharacters[0] >= MAX_SOURCE_PROMPT_CHARACTERS) {
            return "";
        }
        int remaining = MAX_SOURCE_PROMPT_CHARACTERS - sourceCharacters[0];
        String includedSource = source.length() > remaining
                ? source.substring(0, remaining)
                        + "\n/* Source excerpt truncated in LLM prompt; full file was MCP-inspected. */"
                : source;
        sourceCharacters[0] += includedSource.length();
        return "--- LIVE SOURCE AT PR HEAD: " + fileName + " ---\n" + includedSource;
    }

    private String limit(String value, int maxCharacters) {
        if (value == null || value.isBlank()) {
            return "(no patch available)";
        }
        return value.length() > maxCharacters
                ? value.substring(0, maxCharacters) + "\n[diff excerpt truncated]"
                : value;
    }
}
