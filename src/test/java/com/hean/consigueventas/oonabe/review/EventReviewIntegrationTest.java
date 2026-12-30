package com.hean.consigueventas.oonabe.review;

import com.hean.consigueventas.oonabe.auth.security.UserDetailsImpl;
import com.hean.consigueventas.oonabe.booking.entity.EventBooking;
import com.hean.consigueventas.oonabe.common.enums.BookingStatus;
import com.hean.consigueventas.oonabe.common.enums.EventOccurrenceStatus;
import com.hean.consigueventas.oonabe.common.enums.EventStatus;
import com.hean.consigueventas.oonabe.event.entity.Event;
import com.hean.consigueventas.oonabe.event.entity.EventOccurrence;
import com.hean.consigueventas.oonabe.event.repository.EventRepository;
import com.hean.consigueventas.oonabe.profileCliente.entity.CustomerProfile;
import com.hean.consigueventas.oonabe.review.repository.EventReviewRepository;
import com.hean.consigueventas.oonabe.user.entity.User;
import com.hean.consigueventas.oonabe.user.repository.UserRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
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
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Solo reseña un evento quien tuvo una reserva propia y ya terminó su fecha. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class EventReviewIntegrationTest {

    private static final String URL = "/api/v1/events/{id}/reviews";

    @Autowired private MockMvc mvc;
    @Autowired private EventRepository events;
    @Autowired private EventReviewRepository reviews;
    @Autowired private UserRepository users;
    @Autowired private EntityManager em;

    private Event event;

    @BeforeEach
    void publishedEventOfAna() {
        event = events.findByTitle("Taller de Nutrición Consciente y Batch Cooking").orElseThrow();
        event.setStatus(EventStatus.PUBLICADO);
        em.flush();
    }

    @ParameterizedTest
    @EnumSource(value = BookingStatus.class, names = {"CONFIRMADA", "COMPLETADA"})
    void someoneWhoAttendedPublishesOneReview(BookingStatus attended) throws Exception {
        book("user1", attended, EventOccurrenceStatus.PROGRAMADA, -1);
        mvc.perform(get(URL + "/eligibility", event.getId()).with(user(principal("user1"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.canReview").value(true));

        publish("user1", 4, "  Muy claro  ")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.stars").value(4))
                .andExpect(jsonPath("$.comment").value("Muy claro"))
                .andExpect(jsonPath("$.authorName").value("user1"));

        publish("user1", 5, "Otra vez").andExpect(status().isConflict());
        assertThat(reviews.existsByEventIdAndUserId(event.getId(), account("user1").getId())).isTrue();
        mvc.perform(get(URL, event.getId())).andExpect(jsonPath("$.content.length()").value(1));
    }

    @ParameterizedTest
    @EnumSource(value = BookingStatus.class, names = {"CONFIRMADA", "COMPLETADA"}, mode = EnumSource.Mode.EXCLUDE)
    void aBookingThatWasNotConfirmedDoesNotCount(BookingStatus other) throws Exception {
        book("user1", other, EventOccurrenceStatus.PROGRAMADA, -1);
        expectRejected("user1");
    }

    @Test
    void theDateMustHaveFinishedAndNotBeCancelled() throws Exception {
        book("user1", BookingStatus.CONFIRMADA, EventOccurrenceStatus.PROGRAMADA, 1);
        book("user1", BookingStatus.CONFIRMADA, EventOccurrenceStatus.CANCELADA, -1);
        expectRejected("user1");
    }

    @Test
    void someoneElsesBookingDoesNotCount() throws Exception {
        book("user2", BookingStatus.COMPLETADA, EventOccurrenceStatus.PROGRAMADA, -1);
        expectRejected("user1");
    }

    @Test
    void theOrganizerCannotRateTheirOwnEvent() throws Exception {
        book("specialist_ana", BookingStatus.COMPLETADA, EventOccurrenceStatus.PROGRAMADA, -1);
        publish("specialist_ana", 5, "Excelente")
                .andExpect(status().isForbidden())
                .andExpect(status().reason(containsString("organizador")));
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "6", "-1", "4.5", "\"5\"", "null", "true"})
    void onlyWholeRatingsFromOneToFiveAreAccepted(String stars) throws Exception {
        book("user1", BookingStatus.COMPLETADA, EventOccurrenceStatus.PROGRAMADA, -1);
        send("user1", "{\"stars\":" + stars + "}").andExpect(status().isBadRequest());
        assertThat(reviews.existsByEventIdAndUserId(event.getId(), account("user1").getId())).isFalse();
    }

    @Test
    void theCommentIsOptionalAndLimited() throws Exception {
        book("user1", BookingStatus.COMPLETADA, EventOccurrenceStatus.PROGRAMADA, -1);
        publish("user1", 5, "a".repeat(2001)).andExpect(status().isBadRequest());
        publish("user1", 5, "   ").andExpect(status().isCreated()).andExpect(jsonPath("$.comment").isEmpty());
    }

    @Test
    void theSummaryAveragesTheReviewsAndHidesEmails() throws Exception {
        User second = account("user2");
        second.setUsername("persona@correo.com");
        book("user1", BookingStatus.COMPLETADA, EventOccurrenceStatus.PROGRAMADA, -1);
        book(second, BookingStatus.COMPLETADA, EventOccurrenceStatus.PROGRAMADA, -1);
        publish("user1", 5, null).andExpect(status().isCreated());
        mvc.perform(post(URL, event.getId()).with(user(UserDetailsImpl.build(second)))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"stars\":2}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.authorName").value("Usuario de OONA"));

        mvc.perform(get(URL + "/summary", event.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.averageRating").value(3.5))
                .andExpect(jsonPath("$.reviewCount").value(2));
    }

    @Test
    void visitorsReadButCannotPublish() throws Exception {
        mvc.perform(get(URL, event.getId())).andExpect(status().isOk());
        mvc.perform(get(URL, event.getId()).param("size", "51")).andExpect(status().isBadRequest());
        mvc.perform(post(URL, event.getId()).contentType(MediaType.APPLICATION_JSON).content("{\"stars\":5}"))
                .andExpect(status().isUnauthorized());
    }

    @ParameterizedTest
    @EnumSource(value = EventStatus.class, names = "PUBLICADO", mode = EnumSource.Mode.EXCLUDE)
    void anEventThatIsNotPublishedHasNoReviews(EventStatus hidden) throws Exception {
        book("user1", BookingStatus.COMPLETADA, EventOccurrenceStatus.PROGRAMADA, -1);
        event.setStatus(hidden);
        em.flush();
        mvc.perform(get(URL, event.getId())).andExpect(status().isNotFound());
        publish("user1", 5, null).andExpect(status().isNotFound());
    }

    private void expectRejected(String username) throws Exception {
        mvc.perform(get(URL + "/eligibility", event.getId()).with(user(principal(username))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.canReview").value(false));
        publish(username, 5, "No fui").andExpect(status().isForbidden());
        assertThat(reviews.existsByEventIdAndUserId(event.getId(), account(username).getId())).isFalse();
    }

    private ResultActions publish(String username, int stars, String comment) throws Exception {
        return send(username, "{\"stars\":" + stars + ",\"comment\":" + (comment == null ? "null" : "\"" + comment + "\"") + "}");
    }

    private ResultActions send(String username, String body) throws Exception {
        return mvc.perform(post(URL, event.getId()).with(user(principal(username)))
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private void book(String username, BookingStatus status, EventOccurrenceStatus dateStatus, int daysFromNow) {
        book(account(username), status, dateStatus, daysFromNow);
    }

    private void book(User customer, BookingStatus status, EventOccurrenceStatus dateStatus, int daysFromNow) {
        CustomerProfile profile = em.createQuery("select c from CustomerProfile c where c.user = :u", CustomerProfile.class)
                .setParameter("u", customer).getResultStream().findFirst().orElseGet(() -> {
                    CustomerProfile created = new CustomerProfile();
                    created.setUser(customer);
                    created.setFirstNames("Cliente");
                    created.setLastNames("Prueba");
                    em.persist(created);
                    return created;
                });
        EventOccurrence date = new EventOccurrence();
        date.setEvent(event);
        date.setCapacity(10);
        date.setStatus(dateStatus);
        date.setStartsAt(Instant.now().plus(daysFromNow, ChronoUnit.DAYS));
        date.setEndsAt(date.getStartsAt().plus(1, ChronoUnit.HOURS));
        em.persist(date);
        EventBooking booking = new EventBooking();
        booking.setCode("BKG-" + UUID.randomUUID().toString().substring(0, 8));
        booking.setCustomer(profile);
        booking.setOccurrence(date);
        booking.setQuantity((short) 1);
        booking.setUnitPrice(BigDecimal.TEN);
        booking.setTotalAmount(BigDecimal.TEN);
        booking.setCurrency("PEN");
        booking.setStatus(status);
        booking.setCreatedAt(Instant.now());
        em.persist(booking);
        em.flush();
    }

    private User account(String username) {
        return users.findByUsername(username).orElseThrow();
    }

    private UserDetailsImpl principal(String username) {
        return UserDetailsImpl.build(account(username));
    }
}
