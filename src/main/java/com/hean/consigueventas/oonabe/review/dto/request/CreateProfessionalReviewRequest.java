package com.hean.consigueventas.oonabe.review.dto.request;

import com.hean.consigueventas.oonabe.review.entity.ProfessionalReview;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record CreateProfessionalReviewRequest(
        @NotBlank(message = "Escribe un comentario")
        @Size(max = ProfessionalReview.MAX_COMMENT_LENGTH, message = "El comentario admite hasta 1500 caracteres")
        String comment
) {}
