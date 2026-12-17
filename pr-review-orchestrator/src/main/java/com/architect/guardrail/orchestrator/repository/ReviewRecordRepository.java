package com.architect.guardrail.orchestrator.repository;

import com.architect.guardrail.orchestrator.domain.ReviewRecordEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface ReviewRecordRepository extends JpaRepository<ReviewRecordEntity, Long> {

    boolean existsByDeliveryId(String deliveryId);

    Optional<ReviewRecordEntity> findByDeliveryId(String deliveryId);

    @Query("select distinct review from ReviewRecordEntity review "
            + "left join fetch review.findings where review.id = :id")
    Optional<ReviewRecordEntity> findByIdWithFindings(@Param("id") Long id);

    List<ReviewRecordEntity> findAllByOrderByCreatedAtDesc();
}
