package com.hean.consigueventas.oonabe.review.entity;

import com.hean.consigueventas.oonabe.profileProfesional.entity.SpecialistProfile;
import com.hean.consigueventas.oonabe.user.entity.User;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import java.time.Instant;

/** Comentario de texto en el perfil de un profesional; no lleva estrellas ni depende de un evento. */
@Entity
@Table(name = "professional_reviews", uniqueConstraints = {
        @UniqueConstraint(name = "uk_professional_reviews_specialist_user", columnNames = {"specialist_id", "user_id"})
}, indexes = {
        @Index(name = "idx_professional_reviews_specialist_created", columnList = "specialist_id, created_at, id")
})
@Getter
@Setter
public class ProfessionalReview {
    public static final int MAX_COMMENT_LENGTH = 1500;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "specialist_id", nullable = false)
    private SpecialistProfile specialist;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @Column(nullable = false, length = MAX_COMMENT_LENGTH)
    private String comment;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;
}
