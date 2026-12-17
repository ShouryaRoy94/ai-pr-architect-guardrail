package com.architect.guardrail.orchestrator.controller;

import com.architect.guardrail.orchestrator.domain.ReviewRecordEntity;
import com.architect.guardrail.orchestrator.dto.PrReviewSummaryResponse;
import com.architect.guardrail.orchestrator.repository.ReviewRecordRepository;
import com.architect.guardrail.orchestrator.service.PullRequestReviewService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/reviews")
@CrossOrigin(origins = "${guardrail.cors.allowed-origins:http://localhost:4200}")
public class ReviewQueryController {

    private final ReviewRecordRepository repository;
    private final PullRequestReviewService reviewService;

    public ReviewQueryController(
            ReviewRecordRepository repository,
            PullRequestReviewService reviewService
    ) {
        this.repository = repository;
        this.reviewService = reviewService;
    }

    public record CreateReviewRequest(
            @NotBlank(message = "Pull Request URL must not be blank.") String prUrl,
            Boolean postComments
    ) {
    }

    @PostMapping
    public ResponseEntity<?> createReview(
            @Valid @RequestBody CreateReviewRequest request
    ) {
        try {
            ReviewRecordEntity record = reviewService.submitPullRequestUrl(
                    request.prUrl(),
                    request.postComments()
            );
            reviewService.processReviewAsync(record.getId());
            return ResponseEntity.accepted().body(toSummary(record));
        } catch (IllegalArgumentException exception) {
            return ResponseEntity.badRequest().body(Map.of("error", exception.getMessage()));
        }
    }

    @GetMapping
    @Transactional(readOnly = true)
    public List<PrReviewSummaryResponse> listReviews() {
        return repository.findAllByOrderByCreatedAtDesc().stream()
                .map(this::toSummary)
                .toList();
    }

    @GetMapping("/{id}")
    @Transactional(readOnly = true)
    public ResponseEntity<PrReviewSummaryResponse> getReview(@PathVariable Long id) {
        return repository.findById(id)
                .map(record -> ResponseEntity.ok(toSummary(record)))
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    private PrReviewSummaryResponse toSummary(ReviewRecordEntity record) {
        List<PrReviewSummaryResponse.FindingDto> findings =
                record.getFindings().stream()
                        .map(finding -> new PrReviewSummaryResponse.FindingDto(
                                finding.getId(),
                                finding.getFilePath(),
                                finding.getLineNumber(),
                                finding.getSeverity(),
                                finding.getCategory(),
                                finding.getComment(),
                                finding.getSuggestedFix(),
                                finding.getGeneratedTest()
                        ))
                        .toList();

        return new PrReviewSummaryResponse(
                record.getId(),
                record.getDeliveryId(),
                record.getRepoFullName(),
                record.getPrNumber(),
                record.getPrTitle(),
                record.getPrUrl(),
                record.getHeadSha(),
                record.getStatus(),
                record.getOverallSummary(),
                record.getErrorMessage(),
                record.getCreatedAt(),
                record.getCompletedAt(),
                findings
        );
    }
}
