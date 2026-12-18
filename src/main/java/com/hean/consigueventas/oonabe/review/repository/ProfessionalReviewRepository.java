package com.hean.consigueventas.oonabe.review.repository;

import com.hean.consigueventas.oonabe.review.entity.ProfessionalReview;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ProfessionalReviewRepository extends JpaRepository<ProfessionalReview, Long> {
    boolean existsBySpecialistIdAndUserId(Long specialistId, Long userId);

    @EntityGraph(attributePaths = {"user"})
    Page<ProfessionalReview> findBySpecialistId(Long specialistId, Pageable pageable);
}
