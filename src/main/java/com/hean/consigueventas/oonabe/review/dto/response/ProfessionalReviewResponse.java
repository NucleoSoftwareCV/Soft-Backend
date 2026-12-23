package com.hean.consigueventas.oonabe.review.dto.response;

import java.time.Instant;

public record ProfessionalReviewResponse(Long id, String authorName, String comment, Instant createdAt) {}
