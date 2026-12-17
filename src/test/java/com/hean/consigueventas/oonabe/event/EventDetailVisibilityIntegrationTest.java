package com.hean.consigueventas.oonabe.event;

import com.hean.consigueventas.oonabe.auth.security.UserDetailsImpl;
import com.hean.consigueventas.oonabe.common.enums.EventStatus;
import com.hean.consigueventas.oonabe.event.entity.Event;
import com.hean.consigueventas.oonabe.event.entity.EventOccurrence;
import com.hean.consigueventas.oonabe.event.entity.MeetingLink;
import com.hean.consigueventas.oonabe.event.repository.EventRepository;
import com.hean.consigueventas.oonabe.user.repository.UserRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class EventDetailVisibilityIntegrationTest {

    private static final String MEETING = "https://zoom.us/j/solo-asistentes";

    @Autowired private MockMvc mockMvc;
    @Autowired private EventRepository events;
    @Autowired private UserRepository users;
    @Autowired private EntityManager em;

    private Event event;

    @BeforeEach
    void eventOfAnaWithAMeetingLink() {
        Long id = events.findByTitle("Taller de Nutrición Consciente y Batch Cooking").orElseThrow().getId();
        EventOccurrence date = new EventOccurrence();
        date.setEvent(em.find(Event.class, id));
        date.setCapacity(10);
        date.setStartsAt(Instant.now().plusSeconds(86400));
        date.setEndsAt(Instant.now().plusSeconds(90000));
        em.persist(date);
        MeetingLink link = new MeetingLink();
        link.setEventOccurrence(date);
        link.setPlatform("ZOOM");
        link.setMeetingUrl(MEETING);
        link.setPassword("clave-privada");
        em.persist(link);
        date.setMeetingLink(link);
        em.flush();
        em.clear();
        event = em.find(Event.class, id);
    }

    @Test
    void thePublicDetailNeverIncludesTheMeetingLink() throws Exception {
        mockMvc.perform(get("/api/v1/events/{id}", event.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.occurrences").isNotEmpty())
                .andExpect(content().string(not(containsString(MEETING))))
                .andExpect(content().string(not(containsString("clave-privada"))));
    }

    @Test
    void theOwnerStillGetsTheMeetingLinkInManagement() throws Exception {
        mockMvc.perform(get("/api/v1/events/{id}/management", event.getId()).with(as("specialist_ana")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(MEETING)));
    }

    @ParameterizedTest
    @EnumSource(value = EventStatus.class, names = {"BORRADOR", "REVISION"})
    void anUnpublishedEventIsOnlyForItsOwnerAndAdmins(EventStatus unpublished) throws Exception {
        setStatus(unpublished);

        mockMvc.perform(get("/api/v1/events/{id}", event.getId())).andExpect(status().isNotFound());
        mockMvc.perform(get("/api/v1/events/{id}", event.getId()).with(as("specialist_carlos")))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/v1/events/{id}", event.getId()).with(as("specialist_ana"))).andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/events/{id}", event.getId()).with(as("admin_main1"))).andExpect(status().isOk());
    }

    @Test
    void aCancelledEventIsStillVisibleForWhoeverHadIt() throws Exception {
        setStatus(EventStatus.CANCELADO);

        mockMvc.perform(get("/api/v1/events/{id}", event.getId())).andExpect(status().isOk());
    }

    private void setStatus(EventStatus status) {
        event.setStatus(status);
        em.flush();
    }

    private RequestPostProcessor as(String username) {
        return user(UserDetailsImpl.build(users.findByUsername(username).orElseThrow()));
    }
}