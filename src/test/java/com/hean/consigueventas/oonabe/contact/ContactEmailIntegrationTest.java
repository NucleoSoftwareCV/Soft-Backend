package com.hean.consigueventas.oonabe.contact;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ContactEmailIntegrationTest {

    @Autowired private MockMvc mvc;
    @MockitoBean private JavaMailSender mail;

    @ParameterizedTest
    @CsvSource({"true,Soy profesional del bienestar", "false,Interesado en información de Círculo Oona"})
    void aVisitorsRequestIsMailedOnlyToTheTeam(boolean professional, String kind) throws Exception {
        send("{\"email\":\"visita@example.test\",\"profesional\":" + professional + "}").andExpect(status().isOk());

        ArgumentCaptor<SimpleMailMessage> sent = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(mail).send(sent.capture());
        assertThat(sent.getValue().getTo()).containsExactly("test@oona.local");
        assertThat(sent.getValue().getCc()).isNull();
        assertThat(sent.getValue().getBcc()).isNull();
        assertThat(sent.getValue().getText()).contains("visita@example.test", kind);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{}",
            "{\"email\":\"\"}",
            "{\"email\":\"sin-arroba\"}",
            "{\"email\":\"a@example.test\\r\\nBcc: otro@example.test\"}"
    })
    void anInvalidEmailSendsNothing(String body) throws Exception {
        send(body).andExpect(status().isBadRequest());
        verify(mail, never()).send(any(SimpleMailMessage.class));
    }

    @Test
    void malformedJsonSendsNothing() throws Exception {
        send("{").andExpect(status().isBadRequest());
        verify(mail, never()).send(any(SimpleMailMessage.class));
    }

    private ResultActions send(String body) throws Exception {
        return mvc.perform(post("/api/contact/email").contentType(MediaType.APPLICATION_JSON).content(body));
    }
}
