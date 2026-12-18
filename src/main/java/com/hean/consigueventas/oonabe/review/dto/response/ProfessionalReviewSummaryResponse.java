package com.hean.consigueventas.oonabe.review.dto.response;

import java.util.List;

public record ProfessionalReviewSummaryResponse(
        long total,
        List<ProfessionalReviewResponse> reviews,
        int page,
        int size,
        boolean hasMore
) {}
