package com.hean.consigueventas.oonabe.event;

import com.hean.consigueventas.oonabe.common.enums.EventOccurrenceStatus;
import com.hean.consigueventas.oonabe.common.enums.EventStatus;
import com.hean.consigueventas.oonabe.event.entity.Event;
import com.hean.consigueventas.oonabe.event.entity.EventOccurrence;
import com.hean.consigueventas.oonabe.event.repository.EventRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;

import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** El catálogo público solo ofrece eventos publicados con alguna fecha programada por venir. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class EventCatalogUpcomingIntegrationTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private EventRepository events;
    @Autowired private EntityManager em;

    /** Evento que debe aparecer o no; los otros dos son los que lo listan como relacionado. */
    private Event event;
    private Event sameCategory;
    private Event sameOrganizer;

    @BeforeEach
    void prepareRelatedEvents() {
        event = events.findByTitle("Retiro Urbano de Mindfulness y Naturaleza").orElseThrow();
        sameCategory = events.findByTitle("Iniciación a la Meditación Trascendental y del Sonido").orElseThrow();
        sameOrganizer = em.createQuery(
                        "select e from Event e where e.specialist = :owner and e <> :event order by e.id", Event.class)
                .setParameter("owner", event.getSpecialist()).setParameter("event", event)
                .setMaxResults(1).getSingleResult();
        em.createQuery("update EventOccurrence o set o.status = :cancelled where o.event = :event")
                .setParameter("cancelled", EventOccurrenceStatus.CANCELADA).setParameter("event", event)
                .executeUpdate();
        em.clear();
        event = em.find(Event.class, event.getId());
    }

    @Test
    void anEventWithAnUpcomingDateIsListedEvenIfItAlsoHasPastDates() throws Exception {
        addDate(Duration.ofDays(-3), EventOccurrenceStatus.PROGRAMADA);
        addDate(Duration.ofDays(3), EventOccurrenceStatus.PROGRAMADA);

        expectListed(true);
    }

    @Test
    void anEventWhoseDatesAlreadyPassedIsNotListed() throws Exception {
        addDate(Duration.ofDays(-3), EventOccurrenceStatus.PROGRAMADA);

        expectListed(false);
    }

    @Test
    void anEventWhoseUpcomingDatesWereCancelledIsNotListed() throws Exception {
        addDate(Duration.ofDays(3), EventOccurrenceStatus.CANCELADA);

        expectListed(false);
    }

    @Test
    void aDraftIsNotListedEvenWithAnUpcomingDate() throws Exception {
        addDate(Duration.ofDays(3), EventOccurrenceStatus.PROGRAMADA);
        event.setStatus(EventStatus.BORRADOR);
        em.flush();

        expectListed(false);
    }

    private void addDate(Duration fromNow, EventOccurrenceStatus status) {
        EventOccurrence date = new EventOccurrence();
        date.setEvent(event);
        date.setCapacity(10);
        date.setStartsAt(Instant.now().plus(fromNow));
        date.setEndsAt(date.getStartsAt().plus(Duration.ofHours(1)));
        date.setStatus(status);
        em.persist(date);
        em.flush();
    }

    private void expectListed(boolean listed) throws Exception {
        expectIn("/api/v1/events", listed);
        expectIn("/api/v1/events/" + sameCategory.getId() + "/similar", listed);
        expectIn("/api/v1/events/" + sameOrganizer.getId() + "/organizer-events", listed);
    }

    private void expectIn(String url, boolean listed) throws Exception {
        var hasEvent = hasItem(event.getId().intValue());
        mockMvc.perform(get(url).param("size", "100"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[*].id").value(listed ? hasEvent : not(hasEvent)));
    }
}