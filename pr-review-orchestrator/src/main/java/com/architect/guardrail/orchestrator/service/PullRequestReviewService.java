package com.architect.guardrail.orchestrator.service;

import com.architect.guardrail.orchestrator.domain.ReviewFindingEntity;
import com.architect.guardrail.orchestrator.domain.ReviewRecordEntity;
import com.architect.guardrail.orchestrator.domain.ReviewStatus;
import com.architect.guardrail.orchestrator.dto.AgentReviewResult;
import com.architect.guardrail.orchestrator.dto.GeneratedTestDraft;
import com.architect.guardrail.orchestrator.dto.GitHubPrFile;
import com.architect.guardrail.orchestrator.dto.GitHubPullRequestWebhookPayload;
import com.architect.guardrail.orchestrator.dto.ReviewCommentDraft;
import com.architect.guardrail.orchestrator.repository.ReviewRecordRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
public class PullRequestReviewService {

    private static final Logger logger = LoggerFactory.getLogger(PullRequestReviewService.class);
    private static final int MAX_SOURCE_FILES = 5;
    private static final int MAX_SOURCE_CHARACTERS = 100_000;

    private final ReviewRecordRepository repository;
    private final GitHubPrClient gitHubPrClient;
    private final CodeReviewAgentService agentService;
    private final GitHubPrUrlParser urlParser;

    public PullRequestReviewService(
            ReviewRecordRepository repository,
            GitHubPrClient gitHubPrClient,
            CodeReviewAgentService agentService,
            GitHubPrUrlParser urlParser
    ) {
        this.repository = repository;
        this.gitHubPrClient = gitHubPrClient;
        this.agentService = agentService;
        this.urlParser = urlParser;
    }

    @Transactional
    public ReviewRecordEntity enqueueReview(
            String deliveryId,
            GitHubPullRequestWebhookPayload payload
    ) {
        return repository.findByDeliveryId(deliveryId).orElseGet(() -> {
            ReviewRecordEntity record = new ReviewRecordEntity();
            record.setDeliveryId(deliveryId);
            record.setRepoFullName(payload.repository().fullName());
            record.setPrNumber(payload.pullRequest().number());
            record.setPrTitle(payload.pullRequest().title());
            record.setPrUrl(payload.pullRequest().htmlUrl());
            record.setHeadSha(payload.pullRequest().head() != null
                    ? payload.pullRequest().head().sha()
                    : null);
            record.setStatus(ReviewStatus.PENDING);
            return repository.save(record);
        });
    }

    @Transactional
    public ReviewRecordEntity submitPullRequestUrl(String rawPrUrl, Boolean postCommentsOverride) {
        GitHubPrUrlParser.ParsedPrReference parsed = urlParser.parse(rawPrUrl);
        ReviewRecordEntity record = new ReviewRecordEntity();
        record.setDeliveryId("manual-" + UUID.randomUUID());
        record.setRepoFullName(parsed.repoFullName());
        record.setPrNumber(parsed.prNumber());
        record.setPrUrl(parsed.canonicalUrl());
        record.setPrTitle("PR #" + parsed.prNumber());
        record.setPostCommentsOverride(postCommentsOverride);
        record.setStatus(ReviewStatus.PENDING);
        return repository.save(record);
    }

    @Async
    public void processReviewAsync(Long reviewId) {
        ReviewRecordEntity record = repository.findByIdWithFindings(reviewId).orElse(null);
        if (record == null) {
            logger.error("Cannot process review {} because it does not exist.", reviewId);
            return;
        }

        record.setStatus(ReviewStatus.IN_PROGRESS);
        record.setErrorMessage(null);
        repository.save(record);

        try {
            GitHubPrClient.PullRequestDetails prDetails =
                    gitHubPrClient.getPullRequest(record.getRepoFullName(), record.getPrNumber());
            record.setPrTitle(prDetails.title());
            if (prDetails.head() != null && prDetails.head().sha() != null) {
                record.setHeadSha(prDetails.head().sha());
            }
            if (record.getPrUrl() == null && prDetails.htmlUrl() != null) {
                record.setPrUrl(prDetails.htmlUrl());
            }
            repository.save(record);

            List<GitHubPrFile> files = gitHubPrClient.getPullRequestFiles(
                    record.getRepoFullName(),
                    record.getPrNumber()
            );
            Map<String, String> sourceByFile = fetchJavaSources(record, files);
            AgentReviewResult result = agentService.reviewPullRequest(
                    record.getRepoFullName(),
                    record.getPrNumber(),
                    record.getPrTitle(),
                    files,
                    sourceByFile
            );

            Map<String, String> testByTarget = result.generatedTests() != null
                    ? result.generatedTests().stream()
                    .filter(test -> test.targetClass() != null && test.testCode() != null)
                    .collect(Collectors.toMap(
                            GeneratedTestDraft::targetClass,
                            GeneratedTestDraft::testCode,
                            (first, second) -> first + "\n\n" + second
                    ))
                    : Map.of();

            if (result.comments() != null) {
                for (ReviewCommentDraft draft : result.comments()) {
                    ReviewFindingEntity entity = new ReviewFindingEntity();
                    entity.setFilePath(draft.filePath() != null ? draft.filePath() : "general");
                    entity.setLineNumber(draft.lineNumber());
                    entity.setSeverity(draft.severity() != null ? draft.severity() : "INFO");
                    entity.setCategory(draft.category() != null ? draft.category() : "ARCHITECTURE");
                    entity.setComment(draft.comment() != null ? draft.comment() : "");
                    entity.setSuggestedFix(draft.suggestedFix());
                    entity.setGeneratedTest(testByTarget.get(draft.filePath()));
                    record.addFinding(entity);
                }
            }

            record.setOverallSummary(result.overallSummary());
            record.setStatus(ReviewStatus.COMPLETED);
            record.setCompletedAt(Instant.now());
            repository.save(record);

            gitHubPrClient.postIssueComment(
                    record.getRepoFullName(),
                    record.getPrNumber(),
                    formatMarkdownSummary(record, result),
                    record.getPostCommentsOverride()
            );
        } catch (Exception exception) {
            logger.error("Review {} failed: {}", reviewId, exception.getMessage(), exception);
            record.setStatus(ReviewStatus.FAILED);
            record.setErrorMessage(describeFailure(exception));
            record.setCompletedAt(Instant.now());
            repository.save(record);
        }
    }

    private Map<String, String> fetchJavaSources(
            ReviewRecordEntity record,
            List<GitHubPrFile> files
    ) {
        if (record.getHeadSha() == null || record.getHeadSha().isBlank()) {
            return Map.of();
        }

        Map<String, String> sources = new LinkedHashMap<>();
        for (GitHubPrFile file : files) {
            if (sources.size() == MAX_SOURCE_FILES) {
                break;
            }
            if (file.filename() == null
                    || !file.filename().endsWith(".java")
                    || "removed".equalsIgnoreCase(file.status())) {
                continue;
            }
            String source = gitHubPrClient.getFileContentAtRef(
                    record.getRepoFullName(),
                    file.filename(),
                    record.getHeadSha()
            );
            if (source != null && !source.isBlank()) {
                if (source.length() > MAX_SOURCE_CHARACTERS) {
                    throw new IllegalStateException(
                            "Changed Java file exceeds the "
                                    + MAX_SOURCE_CHARACTERS
                                    + "-character AST inspection limit: "
                                    + file.filename()
                    );
                }
                sources.put(file.filename(), source);
            }
        }
        return sources;
    }

    private String describeFailure(Exception exception) {
        String message = exception.getMessage();
        if (message == null || message.isBlank()) {
            message = exception.getClass().getSimpleName();
        }
        return "Review failed: " + message;
    }

    private String formatMarkdownSummary(
            ReviewRecordEntity record,
            AgentReviewResult result
    ) {
        StringBuilder summary = new StringBuilder();
        summary.append("## AI Architectural Guardrail Review - PR #")
                .append(record.getPrNumber())
                .append("\n\n");
        if (result.overallSummary() != null) {
            summary.append(result.overallSummary()).append("\n\n");
        }
        if (result.comments() != null && !result.comments().isEmpty()) {
            summary.append("### Findings\n");
            for (ReviewCommentDraft comment : result.comments()) {
                summary.append("- **[")
                        .append(comment.severity() != null ? comment.severity() : "INFO")
                        .append(" | ")
                        .append(comment.category() != null ? comment.category() : "REVIEW")
                        .append("]** `")
                        .append(comment.filePath())
                        .append("`: ")
                        .append(comment.comment())
                        .append("\n");
            }
        }
        return summary.toString();
    }
}
