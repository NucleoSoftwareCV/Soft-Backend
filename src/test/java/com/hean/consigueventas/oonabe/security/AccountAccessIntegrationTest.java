package com.hean.consigueventas.oonabe.security;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hean.consigueventas.oonabe.auth.repository.PasswordResetTokenRepository;
import com.hean.consigueventas.oonabe.auth.service.PasswordResetService;
import com.hean.consigueventas.oonabe.user.entity.User;
import com.hean.consigueventas.oonabe.user.repository.UserRepository;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mail.MailSendException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Vigencia de la sesión: tokens, cuentas desactivadas y cambio de contraseña. */
@SpringBootTest(properties = {
        "spring.mail.host=smtp.example.test",
        "app.security.auth-rate-limit.max-attempts=1000"})
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class AccountAccessIntegrationTest {

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper json;
    @Autowired private UserRepository users;
    @Autowired private PasswordResetTokenRepository resetTokens;
    @Autowired private PasswordResetService passwordReset;
    @Autowired private EntityManager em;
    @MockitoBean private JavaMailSender mail;
    @Value("${api.security.token.secret}") private String secret;

    private final String name = "acceso" + UUID.randomUUID().toString().substring(0, 8);
    private final String email = name + "@example.test";
    private final String password = "Clave-" + UUID.randomUUID();
    private String access;
    private String refresh;

    @BeforeEach
    void anAccountWithASession() throws Exception {
        send("/api/auth/register", "{\"username\":\"%s\",\"email\":\"%s\",\"password\":\"%s\",\"firstName\":\"A\",\"lastName\":\"B\"}"
                .formatted(name, email, password)).andExpect(status().isCreated());
        JsonNode session = json.readTree(login(password).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
        access = session.get("token").asText();
        refresh = session.get("refreshToken").asText();
    }

    @Test
    void onlyATokenSignedByTheServerAndStillValidIsAccepted() throws Exception {
        me(access).andExpect(status().isOk());

        String[] parts = access.split("\\.");
        String otherUser = encode("{\"sub\":\"admin_main1\",\"exp\":4102444800}");
        me(parts[0] + "." + otherUser + "." + parts[2]).andExpect(status().isUnauthorized());
        me(encode("{\"alg\":\"none\"}") + "." + otherUser + ".").andExpect(status().isUnauthorized());
        me(refresh).andExpect(status().isUnauthorized());
        me(signed(secret, Instant.now().minusSeconds(1))).andExpect(status().isUnauthorized());
        me(signed("otra-clave-otra-clave-otra-clave-otra-clave-otra-clave-otra-clave-", Instant.now().plusSeconds(60)))
                .andExpect(status().isUnauthorized());
        me(signed(secret, Instant.now().plusSeconds(60))).andExpect(status().isOk());
    }

    @Test
    void aDeactivatedAccountLosesItsSession() throws Exception {
        User account = users.findByUsername(name).orElseThrow();
        account.setActive(false);
        em.flush();

        me(access).andExpect(status().isUnauthorized());
        refresh(refresh).andExpect(status().isForbidden());
        login(password).andExpect(status().isUnauthorized());
    }

    @Test
    void changingThePasswordClosesTheOpenSessions() throws Exception {
        passwordReset.requestReset(email);
        ArgumentCaptor<SimpleMailMessage> sent = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(mail).send(sent.capture());
        String token = sent.getValue().getText().replaceAll("(?s).*token=([0-9a-f-]+).*", "$1");

        send("/api/auth/reset-password", "{\"token\":\"%s\",\"newPassword\":\"Nueva-%s\"}".formatted(token, password))
                .andExpect(status().isOk());

        refresh(refresh).andExpect(status().isForbidden());
        login(password).andExpect(status().isUnauthorized());
        login("Nueva-" + password).andExpect(status().isOk());
    }

    @Test
    void aMailFailureDoesNotRevealWhetherTheAccountExists() throws Exception {
        doThrow(new MailSendException("sin conexión")).when(mail).send(any(SimpleMailMessage.class));

        String existing = send("/api/auth/forgot-password", "{\"email\":\"" + email + "\"}")
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String unknown = send("/api/auth/forgot-password", "{\"email\":\"nadie-" + email + "\"}")
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(existing).isEqualTo(unknown);
    }

    private ResultActions login(String withPassword) throws Exception {
        return send("/api/auth/login", "{\"username\":\"%s\",\"password\":\"%s\"}".formatted(email, withPassword));
    }

    private ResultActions refresh(String token) throws Exception {
        return send("/api/auth/refresh-token", "{\"refreshToken\":\"" + token + "\"}");
    }

    private ResultActions me(String token) throws Exception {
        return mvc.perform(get("/api/users/me").header("Authorization", "Bearer " + token));
    }

    private ResultActions send(String url, String body) throws Exception {
        return mvc.perform(post(url).contentType("application/json").content(body));
    }

    private String signed(String key, Instant expiration) {
        return Jwts.builder().subject(name).expiration(Date.from(expiration))
                .signWith(Keys.hmacShaKeyFor(key.getBytes(StandardCharsets.UTF_8))).compact();
    }

    private static String encode(String value) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(value.getBytes(StandardCharsets.UTF_8));
    }
}
