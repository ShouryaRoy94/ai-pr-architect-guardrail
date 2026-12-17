package com.architect.guardrail.orchestrator.controller;

import com.architect.guardrail.orchestrator.config.GuardrailProperties;
import com.architect.guardrail.orchestrator.domain.ReviewRecordEntity;
import com.architect.guardrail.orchestrator.dto.GitHubPullRequestWebhookPayload;
import com.architect.guardrail.orchestrator.security.GitHubWebhookSignatureVerifier;
import com.architect.guardrail.orchestrator.service.PullRequestReviewService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;
import java.util.Set;
import java.util.UUID;

@RestController
@RequestMapping("/api/webhooks/github")
public class GitHubWebhookController {

    private static final Set<String> SUPPORTED_ACTIONS =
            Set.of("opened", "synchronize", "reopened");

    private final GuardrailProperties properties;
    private final GitHubWebhookSignatureVerifier signatureVerifier;
    private final PullRequestReviewService reviewService;
    private final ObjectMapper objectMapper;

    public GitHubWebhookController(
            GuardrailProperties properties,
            GitHubWebhookSignatureVerifier signatureVerifier,
            PullRequestReviewService reviewService,
            ObjectMapper objectMapper
    ) {
        this.properties = properties;
        this.signatureVerifier = signatureVerifier;
        this.reviewService = reviewService;
        this.objectMapper = objectMapper;
    }

    @PostMapping
    public ResponseEntity<?> handleWebhook(
            @RequestHeader(value = "X-GitHub-Event", required = false) String eventType,
            @RequestHeader(value = "X-GitHub-Delivery", required = false) String deliveryId,
            @RequestHeader(value = "X-Hub-Signature-256", required = false) String signature,
            @RequestBody byte[] rawBody
    ) {
        if (!signatureVerifier.isValid(properties.webhookSecret(), rawBody, signature)) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("error", "Invalid webhook signature"));
        }

        if (!"pull_request".equals(eventType)) {
            return ResponseEntity.ok(Map.of(
                    "ignored", true,
                    "reason", "Unsupported event: " + eventType
            ));
        }

        try {
            GitHubPullRequestWebhookPayload payload =
                    objectMapper.readValue(rawBody, GitHubPullRequestWebhookPayload.class);
            if (payload.pullRequest() == null
                    || payload.repository() == null
                    || !SUPPORTED_ACTIONS.contains(payload.action())) {
                return ResponseEntity.ok(Map.of(
                        "ignored", true,
                        "action", payload.action()
                ));
            }

            String effectiveDeliveryId = deliveryId != null && !deliveryId.isBlank()
                    ? deliveryId
                    : UUID.randomUUID().toString();

            ReviewRecordEntity record =
                    reviewService.enqueueReview(effectiveDeliveryId, payload);

            if (record.getStatus() == com.architect.guardrail.orchestrator.domain.ReviewStatus.PENDING
                    && record.getCompletedAt() == null) {
                reviewService.processReviewAsync(record.getId());
            }

            return ResponseEntity.accepted().body(Map.of(
                    "reviewId", record.getId(),
                    "deliveryId", record.getDeliveryId(),
                    "status", record.getStatus().name()
            ));
        } catch (Exception exception) {
            return ResponseEntity.badRequest()
                    .body(Map.of(
                            "error",
                            "Invalid pull_request payload: " + exception.getMessage()
                    ));
        }
    }
}
