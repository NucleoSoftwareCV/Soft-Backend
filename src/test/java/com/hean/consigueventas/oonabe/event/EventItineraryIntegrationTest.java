package com.hean.consigueventas.oonabe.event;

import com.hean.consigueventas.oonabe.auth.security.UserDetailsImpl;
import com.hean.consigueventas.oonabe.common.enums.EventStatus;
import com.hean.consigueventas.oonabe.event.entity.Event;
import com.hean.consigueventas.oonabe.event.repository.EventRepository;
import com.hean.consigueventas.oonabe.user.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.annotation.Transactional;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class EventItineraryIntegrationTest {

    private static final String URL = "/api/v1/events/{id}/itinerary";
    private static final String TWO_ACTIVITIES = """
            [{"startTime":"17:00","endTime":"17:30","title":"Bienvenida","description":"Té"},
             {"startTime":"17:30","endTime":"18:30","title":"Práctica"}]
            """;

    @Autowired private MockMvc mockMvc;
    @Autowired private EventRepository events;
    @Autowired private UserRepository users;

    private Event event;

    @BeforeEach
    void loadEventOfAna() {
        event = events.findByTitle("Taller de Nutrición Consciente y Batch Cooking").orElseThrow();
    }

    @Test
    void visitorsSeeTheItineraryOfAPublishedEvent() throws Exception {
        saveItinerary();

        mockMvc.perform(get(URL, event.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].title").value("Bienvenida"))
                .andExpect(jsonPath("$[0].startTime").value(org.hamcrest.Matchers.startsWith("17:00")))
                .andExpect(jsonPath("$[1].title").value("Práctica"));
    }

    @Test
    void theItineraryOfADraftIsOnlyForItsOwnerAndAdmins() throws Exception {
        saveItinerary();
        event.setStatus(EventStatus.BORRADOR);
        events.saveAndFlush(event);

        // 401: si al dueño se le vencio la sesion, el frontend la renueva y reintenta.
        mockMvc.perform(get(URL, event.getId())).andExpect(status().isUnauthorized());
        mockMvc.perform(get(URL, event.getId()).with(as("specialist_carlos"))).andExpect(status().isNotFound());
        mockMvc.perform(get(URL, event.getId()).with(as("specialist_ana")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2));
        mockMvc.perform(get(URL, event.getId()).with(as("admin_main1")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2));
    }

    @Test
    void editingStillRequiresOwningTheEvent() throws Exception {
        mockMvc.perform(put(URL, event.getId()).contentType(MediaType.APPLICATION_JSON).content(TWO_ACTIVITIES))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(put(URL, event.getId()).with(as("specialist_carlos"))
                        .contentType(MediaType.APPLICATION_JSON).content(TWO_ACTIVITIES))
                .andExpect(status().isForbidden());
    }

    @Test
    void anUnknownEventIsNotFound() throws Exception {
        mockMvc.perform(get(URL, 999999)).andExpect(status().isNotFound());
    }

    private void saveItinerary() throws Exception {
        mockMvc.perform(put(URL, event.getId()).with(as("specialist_ana"))
                        .contentType(MediaType.APPLICATION_JSON).content(TWO_ACTIVITIES))
                .andExpect(status().isOk());
    }

    private RequestPostProcessor as(String username) {
        return user(UserDetailsImpl.build(users.findByUsername(username).orElseThrow()));
    }
}
