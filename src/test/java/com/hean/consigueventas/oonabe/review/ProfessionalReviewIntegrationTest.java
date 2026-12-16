package com.hean.consigueventas.oonabe.review;

import com.hean.consigueventas.oonabe.auth.security.UserDetailsImpl;
import com.hean.consigueventas.oonabe.booking.entity.EventBooking;
import com.hean.consigueventas.oonabe.booking.entity.SessionBooking;
import com.hean.consigueventas.oonabe.common.enums.BookingStatus;
import com.hean.consigueventas.oonabe.common.enums.EventOccurrenceStatus;
import com.hean.consigueventas.oonabe.common.enums.PublicationStatus;
import com.hean.consigueventas.oonabe.common.enums.SessionModality;
import com.hean.consigueventas.oonabe.event.entity.Event;
import com.hean.consigueventas.oonabe.event.entity.EventOccurrence;
import com.hean.consigueventas.oonabe.oneToOneSession.entity.OneToOneService;
import com.hean.consigueventas.oonabe.profileCliente.entity.CustomerProfile;
import com.hean.consigueventas.oonabe.profileProfesional.entity.SpecialistProfile;
import com.hean.consigueventas.oonabe.profileProfesional.repository.SpecialistProfileRepository;
import com.hean.consigueventas.oonabe.review.entity.ProfessionalReview;
import com.hean.consigueventas.oonabe.review.repository.ProfessionalReviewRepository;
import com.hean.consigueventas.oonabe.user.entity.User;
import com.hean.consigueventas.oonabe.user.repository.UserRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class ProfessionalReviewIntegrationTest {

    private static final String URL = "/api/v1/specialist-profiles/slug/{slug}/reviews";

    @Autowired private MockMvc mockMvc;
    @Autowired private UserRepository users;
    @Autowired private SpecialistProfileRepository specialists;
    @Autowired private ProfessionalReviewRepository reviews;
    @Autowired private EntityManager em;

    private SpecialistProfile ana;
    private SpecialistProfile carlos;

    @BeforeEach
    void loadProfiles() {
        ana = profileOf("specialist_ana");
        carlos = profileOf("specialist_carlos");
    }

    @Test
    void visitorsReadOnlyTheReviewsOfThatProfessionalNewestFirst() throws Exception {
        save(ana, "user1", "El primero", "2026-12-01T10:00:00Z");
        save(ana, "user2", "El segundo", "2026-12-02T10:00:00Z");
        save(carlos, "user1", "De otro perfil", "2026-12-03T10:00:00Z");

        mockMvc.perform(get(URL, ana.getSlug()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(2))
                .andExpect(jsonPath("$.reviews.length()").value(2))
                .andExpect(jsonPath("$.reviews[0].comment").value("El segundo"))
                .andExpect(jsonPath("$.reviews[0].authorName").value("user2"))
                .andExpect(jsonPath("$.reviews[0].createdAt").value("2026-12-02T10:00:00Z"))
                .andExpect(jsonPath("$.hasMore").value(false));
    }

    @Test
    void paginatesAndTellsWhetherThereAreMore() throws Exception {
        save(ana, "user1", "El primero", "2026-12-01T10:00:00Z");
        save(ana, "user2", "El segundo", "2026-12-02T10:00:00Z");

        mockMvc.perform(get(URL, ana.getSlug()).param("size", "1"))
                .andExpect(jsonPath("$.reviews[0].comment").value("El segundo"))
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(1))
                .andExpect(jsonPath("$.hasMore").value(true));
        mockMvc.perform(get(URL, ana.getSlug()).param("size", "1").param("page", "1"))
                .andExpect(jsonPath("$.reviews[0].comment").value("El primero"))
                .andExpect(jsonPath("$.total").value(2))
                .andExpect(jsonPath("$.hasMore").value(false));
        mockMvc.perform(get(URL, ana.getSlug()).param("size", "51"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void neverPublishesAnEmailAsAuthorName() throws Exception {
        User author = account("user1");
        author.setUsername("persona@correo.com");
        users.saveAndFlush(author);
        save(ana, author, "Comentario", "2026-12-01T10:00:00Z");

        mockMvc.perform(get(URL, ana.getSlug()))
                .andExpect(jsonPath("$.reviews[0].authorName").value("Usuario de OONA"));
    }

    @Test
    void someoneWithAFinishedBookingPublishesOneReview() throws Exception {
        bookSession(ana, "user1", BookingStatus.COMPLETADA, -1);
        bookSession(carlos, "user1", BookingStatus.CONFIRMADA, -1);
        publish(ana, "user1", "  Muy buena sesión  ")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").isNumber())
                .andExpect(jsonPath("$.comment").value("Muy buena sesión"))
                .andExpect(jsonPath("$.authorName").value("user1"));

        publish(ana, "user1", "Otro")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Ya publicaste un comentario en este perfil."));
        publish(carlos, "user1", "En otro perfil sí").andExpect(status().isCreated());
        assertThat(reviews.existsBySpecialistIdAndUserId(ana.getId(), account("user1").getId())).isTrue();
    }

    @Test
    void withoutAFinishedBookingWithThatProfessionalItIsRejected() throws Exception {
        rejectsForLackOfBooking();

        bookSession(carlos, "user1", BookingStatus.COMPLETADA, -1);  // otro profesional
        bookSession(ana, "user2", BookingStatus.COMPLETADA, -1);     // otra persona
        bookSession(ana, "user1", BookingStatus.CONFIRMADA, 1);      // aún no ocurre
        bookSession(ana, "user1", BookingStatus.CANCELADA, -1);
        bookSession(ana, "user1", BookingStatus.NO_ASISTIO, -1);
        bookSession(ana, "user1", BookingStatus.ACEPTADA, -1);       // nunca se pagó
        rejectsForLackOfBooking();
    }

    @Test
    void aFinishedEventAlsoCountsUnlessItsDateWasCancelled() throws Exception {
        EventOccurrence date = bookEvent(ana, "user1", 1);
        rejectsForLackOfBooking();

        date.setStartsAt(Instant.now().minus(2, ChronoUnit.DAYS));
        date.setEndsAt(Instant.now().minus(1, ChronoUnit.DAYS));
        date.setStatus(EventOccurrenceStatus.CANCELADA);
        em.flush();
        rejectsForLackOfBooking();

        date.setStatus(EventOccurrenceStatus.FINALIZADA);
        em.flush();
        publish(ana, "user1", "Gran taller").andExpect(status().isCreated());
    }

    @Test
    void theProfessionalCannotReviewTheirOwnProfile() throws Exception {
        publish(ana, "specialist_ana", "Soy genial")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("No puedes comentar tu propio perfil."));
    }

    @Test
    void publishingRequiresAnActiveSession() throws Exception {
        mockMvc.perform(post(URL, ana.getSlug()).contentType(MediaType.APPLICATION_JSON).content("{\"comment\":\"Hola\"}"))
                .andExpect(status().isUnauthorized());

        User inactive = account("user1");
        inactive.setActive(false);
        users.saveAndFlush(inactive);
        publish(ana, "user1", "Hola").andExpect(status().isBadRequest());
    }

    @Test
    void rejectsEmptyAndTooLongComments() throws Exception {
        bookSession(ana, "user1", BookingStatus.COMPLETADA, -1);
        publish(ana, "user1", "   ").andExpect(status().isBadRequest());
        publish(ana, "user1", "a".repeat(1501)).andExpect(status().isBadRequest());
        publish(ana, "user1", "a".repeat(1500)).andExpect(status().isCreated());
    }

    @Test
    void unknownOrHiddenProfilesAreNotFound() throws Exception {
        mockMvc.perform(get(URL, "no-existe")).andExpect(status().isNotFound());

        ana.setPublicationStatus(PublicationStatus.BORRADOR);
        specialists.saveAndFlush(ana);
        mockMvc.perform(get(URL, ana.getSlug())).andExpect(status().isNotFound());
        publish(ana, "user1", "Hola").andExpect(status().isNotFound());
    }

    private ResultActions publish(SpecialistProfile profile, String username, String comment) throws Exception {
        return mockMvc.perform(post(URL, profile.getSlug())
                .with(user(UserDetailsImpl.build(account(username))))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"comment\":\"" + comment + "\"}"));
    }

    private void rejectsForLackOfBooking() throws Exception {
        publish(ana, "user1", "Hola")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(
                        "Para comentar necesitas haber tenido una cita o un evento con este profesional."));
    }

    private void bookSession(SpecialistProfile profile, String username, BookingStatus status, int endsInDays) {
        OneToOneService service = new OneToOneService();
        service.setSpecialist(profile);
        service.setSlug("cita-" + UUID.randomUUID());
        service.setTitle("Consulta");
        service.setDescription("Servicio de prueba");
        service.setDurationMinutes(60);
        service.setModality(SessionModality.ONLINE);
        service.setPrice(new BigDecimal("50.00"));
        em.persist(service);

        SessionBooking booking = new SessionBooking();
        booking.setCode(UUID.randomUUID().toString().substring(0, 30));
        booking.setCustomer(customerOf(username));
        booking.setService(service);
        booking.setSpecialist(profile);
        booking.setEndsAt(Instant.now().plus(endsInDays, ChronoUnit.DAYS));
        booking.setStartsAt(booking.getEndsAt().minus(1, ChronoUnit.HOURS));
        booking.setModality(SessionModality.ONLINE);
        booking.setPrice(service.getPrice());
        booking.setCurrency("PEN");
        booking.setStatus(status);
        em.persist(booking);
        em.flush();
    }

    private EventOccurrence bookEvent(SpecialistProfile profile, String username, int endsInDays) {
        Event event = em.createQuery("select e from Event e where e.specialist.id = :id", Event.class)
                .setParameter("id", profile.getId()).setMaxResults(1).getSingleResult();
        EventOccurrence date = new EventOccurrence();
        date.setEvent(event);
        date.setCapacity(10);
        date.setEndsAt(Instant.now().plus(endsInDays, ChronoUnit.DAYS));
        date.setStartsAt(date.getEndsAt().minus(1, ChronoUnit.HOURS));
        em.persist(date);

        EventBooking booking = new EventBooking();
        booking.setCode(UUID.randomUUID().toString().substring(0, 30));
        booking.setCustomer(customerOf(username));
        booking.setOccurrence(date);
        booking.setUnitPrice(BigDecimal.TEN);
        booking.setTotalAmount(BigDecimal.TEN);
        booking.setCurrency("PEN");
        booking.setStatus(BookingStatus.CONFIRMADA);
        em.persist(booking);
        em.flush();
        return date;
    }

    private CustomerProfile customerOf(String username) {
        User person = account(username);
        return em.createQuery("select c from CustomerProfile c where c.user.id = :id", CustomerProfile.class)
                .setParameter("id", person.getId()).getResultStream().findFirst()
                .orElseGet(() -> {
                    CustomerProfile customer = new CustomerProfile();
                    customer.setUser(person);
                    customer.setFirstNames("Cliente");
                    customer.setLastNames("Prueba");
                    em.persist(customer);
                    return customer;
                });
    }

    private void save(SpecialistProfile profile, String username, String comment, String createdAt) {
        save(profile, account(username), comment, createdAt);
    }

    private void save(SpecialistProfile profile, User author, String comment, String createdAt) {
        ProfessionalReview review = new ProfessionalReview();
        review.setSpecialist(profile);
        review.setUser(author);
        review.setComment(comment);
        review.setCreatedAt(Instant.parse(createdAt));
        reviews.saveAndFlush(review);
    }

    private User account(String username) {
        return users.findByUsername(username).orElseThrow();
    }

    private SpecialistProfile profileOf(String username) {
        return specialists.findByUserId(account(username).getId()).orElseThrow();
    }
}
