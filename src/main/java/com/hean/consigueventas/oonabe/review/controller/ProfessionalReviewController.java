package com.hean.consigueventas.oonabe.review.controller;

import com.hean.consigueventas.oonabe.auth.security.UserDetailsImpl;
import com.hean.consigueventas.oonabe.common.config.OpenApiConfig;
import com.hean.consigueventas.oonabe.review.dto.request.CreateProfessionalReviewRequest;
import com.hean.consigueventas.oonabe.review.dto.response.ProfessionalReviewResponse;
import com.hean.consigueventas.oonabe.review.dto.response.ProfessionalReviewSummaryResponse;
import com.hean.consigueventas.oonabe.review.service.ProfessionalReviewService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/specialist-profiles/slug/{slug}/reviews")
@Validated
@Tag(name = "Comentarios de profesionales", description = "Comentarios de texto en el perfil publico de un profesional.")
public class ProfessionalReviewController {
    private final ProfessionalReviewService reviewService;

    public ProfessionalReviewController(ProfessionalReviewService reviewService) {
        this.reviewService = reviewService;
    }

    @GetMapping
    @Operation(summary = "Listar comentarios de un profesional",
            description = "Devuelve los comentarios del perfil publicado, del mas reciente al mas antiguo.")
    public ResponseEntity<ProfessionalReviewSummaryResponse> list(
            @PathVariable String slug,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "10") @Min(1) @Max(50) int size) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(reviewService.getReviews(slug, page, size));
    }

    @PostMapping
    @Operation(summary = "Comentar el perfil de un profesional",
            description = "Un comentario por persona. El profesional no puede comentar su propio perfil.",
            security = @SecurityRequirement(name = OpenApiConfig.BEARER_AUTH))
    public ResponseEntity<ProfessionalReviewResponse> create(
            @PathVariable String slug,
            @Valid @RequestBody CreateProfessionalReviewRequest request,
            @AuthenticationPrincipal UserDetailsImpl principal) {
        return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore())
                .body(reviewService.createReview(slug, principal.getId(), request));
    }
}
