package com.hean.consigueventas.oonabe.review.service;

import com.hean.consigueventas.oonabe.booking.repository.EventBookingRepository;
import com.hean.consigueventas.oonabe.booking.repository.SessionBookingRepository;
import com.hean.consigueventas.oonabe.common.enums.ApprovalStatus;
import com.hean.consigueventas.oonabe.common.enums.BookingStatus;
import com.hean.consigueventas.oonabe.common.enums.EventOccurrenceStatus;
import com.hean.consigueventas.oonabe.common.enums.PublicationStatus;
import com.hean.consigueventas.oonabe.common.exception.BusinessLogicException;
import com.hean.consigueventas.oonabe.common.exception.ResourceNotFoundException;
import com.hean.consigueventas.oonabe.profileProfesional.entity.SpecialistProfile;
import com.hean.consigueventas.oonabe.profileProfesional.repository.SpecialistProfileRepository;
import com.hean.consigueventas.oonabe.review.dto.request.CreateProfessionalReviewRequest;
import com.hean.consigueventas.oonabe.review.dto.response.ProfessionalReviewResponse;
import com.hean.consigueventas.oonabe.review.dto.response.ProfessionalReviewSummaryResponse;
import com.hean.consigueventas.oonabe.review.entity.ProfessionalReview;
import com.hean.consigueventas.oonabe.review.repository.ProfessionalReviewRepository;
import com.hean.consigueventas.oonabe.user.entity.User;
import com.hean.consigueventas.oonabe.user.repository.UserRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.Clock;
import java.time.Instant;
import java.util.List;

@Service
@Transactional(readOnly = true)
public class ProfessionalReviewService {
    private final ProfessionalReviewRepository reviewRepository;
    private final SpecialistProfileRepository specialistRepository;
    private final UserRepository userRepository;
    private final EventBookingRepository eventBookingRepository;
    private final SessionBookingRepository sessionBookingRepository;
    private final Clock clock;

    public ProfessionalReviewService(ProfessionalReviewRepository reviewRepository,
                                     SpecialistProfileRepository specialistRepository,
                                     UserRepository userRepository,
                                     EventBookingRepository eventBookingRepository,
                                     SessionBookingRepository sessionBookingRepository, Clock clock) {
        this.reviewRepository = reviewRepository;
        this.specialistRepository = specialistRepository;
        this.userRepository = userRepository;
        this.eventBookingRepository = eventBookingRepository;
        this.sessionBookingRepository = sessionBookingRepository;
        this.clock = clock;
    }

    public ProfessionalReviewSummaryResponse getReviews(String slug, int page, int size) {
        SpecialistProfile specialist = publicProfile(slug);
        Page<ProfessionalReview> reviews = reviewRepository.findBySpecialistId(specialist.getId(),
                PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "createdAt", "id")));
        return new ProfessionalReviewSummaryResponse(reviews.getTotalElements(),
                reviews.map(this::toResponse).getContent(), page, size, reviews.hasNext());
    }

    @Transactional
    public ProfessionalReviewResponse createReview(String slug, Long userId, CreateProfessionalReviewRequest request) {
        SpecialistProfile specialist = publicProfile(slug);
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("Cuenta no encontrada."));
        if (!user.isActive()) {
            throw new BusinessLogicException("Tu cuenta no está activa.");
        }
        if (specialist.getUser().getId().equals(userId)) {
            throw new BusinessLogicException("No puedes comentar tu propio perfil.");
        }
        if (reviewRepository.existsBySpecialistIdAndUserId(specialist.getId(), userId)) {
            throw new BusinessLogicException("Ya publicaste un comentario en este perfil.");
        }
        if (!hasFinishedBooking(specialist.getId(), userId)) {
            throw new BusinessLogicException(
                    "Para comentar necesitas haber tenido una cita o un evento con este profesional.");
        }
        ProfessionalReview review = new ProfessionalReview();
        review.setSpecialist(specialist);
        review.setUser(user);
        review.setComment(request.comment().strip());
        review.setCreatedAt(clock.instant());
        // UNIQUE(specialist_id, user_id) es la proteccion definitiva ante envios simultaneos.
        return toResponse(reviewRepository.saveAndFlush(review));
    }

    /** Mismo criterio que las reseñas de eventos: reserva confirmada o completada cuya fecha ya terminó. */
    private boolean hasFinishedBooking(Long specialistId, Long userId) {
        List<BookingStatus> valid = List.of(BookingStatus.CONFIRMADA, BookingStatus.COMPLETADA);
        Instant now = clock.instant();
        return sessionBookingRepository.hasFinishedSessionWithSpecialist(specialistId, userId, valid, now)
                || eventBookingRepository.hasFinishedEventWithSpecialist(
                        specialistId, userId, valid, EventOccurrenceStatus.CANCELADA, now);
    }

    private SpecialistProfile publicProfile(String slug) {
        return specialistRepository.findBySlugAndApprovalStatusAndPublicationStatus(
                        slug, ApprovalStatus.APROBADO, PublicationStatus.PUBLICADO)
                .orElseThrow(() -> new ResourceNotFoundException("Perfil profesional no encontrado."));
    }

    private ProfessionalReviewResponse toResponse(ProfessionalReview review) {
        return new ProfessionalReviewResponse(review.getId(),
                EventReviewService.publicName(review.getUser().getUsername()),
                review.getComment(), review.getCreatedAt());
    }
}
