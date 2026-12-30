package com.hean.consigueventas.oonabe.booking;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hean.consigueventas.oonabe.auth.security.UserDetailsImpl;
import com.hean.consigueventas.oonabe.booking.dto.ProfessionalBookingDtos.Decision;
import com.hean.consigueventas.oonabe.booking.repository.EventBookingRepository;
import com.hean.consigueventas.oonabe.booking.service.ProfessionalBookingService;
import com.hean.consigueventas.oonabe.common.enums.BookingStatus;
import com.hean.consigueventas.oonabe.common.enums.EventOccurrenceStatus;
import com.hean.consigueventas.oonabe.common.enums.EventStatus;
import com.hean.consigueventas.oonabe.payment.domain.PaymentStatus;
import com.hean.consigueventas.oonabe.payment.domain.PurchaseOrderStatus;
import com.hean.consigueventas.oonabe.payment.repository.PurchaseOrderRepository;
import com.hean.consigueventas.oonabe.user.entity.User;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Reglas de la orden y del pago vistas desde la API: precio, cupos, dueño y avisos. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class CheckoutRulesIntegrationTest {
    private static final String CHECKOUT = "/api/v1/payments/checkout";
    private static final String NOTIFICATIONS = "/api/v1/notifications";
    private static final String VALID_CARD = """
            {"method":"TARJETA","cardNumber":"4111111111111111","cardHolder":"Prueba","cardExpiration":"12/30","cardCvv":"123"}""";

    @Autowired EntityManager em;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired EventBookingRepository bookings;
    @Autowired PurchaseOrderRepository orders;
    @Autowired ProfessionalBookingService professionalBookings;

    private BookingFixtures.Fixture fixture;
    private User stranger;

    @BeforeEach void setup() {
        fixture = BookingFixtures.create(em, "checkout");
        stranger = BookingFixtures.create(em, "checkout-other").client();
    }

    // --- Precio y cupos -----------------------------------------------------------------------

    @Test void thePriceComesFromTheEventAndNotFromTheRequest() throws Exception {
        order("""
                {"items":[{"itemType":"EVENTO","referenceId":%d,"quantity":2,"unitPrice":0.01,"totalAmount":0.01}],
                 "totalAmount":0.01,"totalDiscount":49.99}""".formatted(fixture.occurrence().getId()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.totalAmount").value(50.00))
                .andExpect(jsonPath("$.totalDiscount").value(0));
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "-1", "null", "99999", "\"abc\""})
    void anInvalidQuantityIsRejected(String quantity) throws Exception {
        orderSeats(quantity).andExpect(status().isBadRequest());
        assertThat(fixture.occurrence().getReservedSpots()).isZero();
    }

    @Test void theLastSeatCanBeTakenButNotOneMore() throws Exception {
        orderSeats("11").andExpect(status().isBadRequest());
        assertThat(fixture.occurrence().getReservedSpots()).isZero();
        orderSeats("10").andExpect(status().isCreated());
        assertThat(fixture.occurrence().getReservedSpots()).isEqualTo(10);
    }

    @ParameterizedTest
    @EnumSource(value = EventStatus.class, names = "PUBLICADO", mode = EnumSource.Mode.EXCLUDE)
    void anEventThatIsNotPublishedCannotBeBooked(EventStatus hidden) throws Exception {
        fixture.occurrence().getEvent().setStatus(hidden);
        orderSeats("1").andExpect(status().isBadRequest());
    }

    @Test void aCancelledOrStartedDateCannotBeBooked() throws Exception {
        fixture.occurrence().setStatus(EventOccurrenceStatus.CANCELADA);
        orderSeats("1").andExpect(status().isBadRequest());
        fixture.occurrence().setStatus(EventOccurrenceStatus.PROGRAMADA);
        fixture.occurrence().setStartsAt(Instant.now().minusSeconds(1));
        orderSeats("1").andExpect(status().isBadRequest());
    }

    @Test void onlyADateThatExistsCanBeOrdered() throws Exception {
        long session = em.createQuery("select min(s.id) from OneToOneService s", Long.class).getSingleResult();
        long withoutDates = eventWithoutDates();
        order("{\"items\":[{\"itemType\":\"SESION\",\"referenceId\":" + session + ",\"quantity\":1}]}")
                .andExpect(status().isBadRequest());
        order("{\"items\":[{\"itemType\":\"EVENTO\",\"referenceId\":" + withoutDates + ",\"quantity\":1}]}")
                .andExpect(status().isNotFound());
    }

    @Test void thereCannotBeMoreAttendeesThanSeats() throws Exception {
        String attendee = "{\"name\":\"Ana\",\"email\":\"ana@example.test\"}";
        String body = "{\"items\":[{\"itemType\":\"EVENTO\",\"referenceId\":" + fixture.occurrence().getId()
                + ",\"quantity\":1,\"attendees\":[%s]}]}";
        order(body.formatted(attendee + "," + attendee)).andExpect(status().isBadRequest());
        assertThat(fixture.occurrence().getReservedSpots()).isZero();
        order(body.formatted(attendee)).andExpect(status().isCreated());
    }

    /** Un evento publicado sin fechas cuyo número no coincide con el de ninguna fecha. */
    private long eventWithoutDates() {
        var source = fixture.occurrence().getEvent();
        long lastDate = em.createQuery("select max(o.id) from EventOccurrence o", Long.class).getSingleResult();
        long id;
        do {
            var event = new com.hean.consigueventas.oonabe.event.entity.Event();
            event.setTitle("Sin fechas");
            event.setDescription("Evento sin fechas");
            event.setCategory(source.getCategory());
            event.setSpecialist(source.getSpecialist());
            event.setModality(source.getModality());
            event.setPriceFrom(source.getPriceFrom());
            event.setStatus(EventStatus.PUBLICADO);
            event.setPaymentMethod(source.getPaymentMethod());
            em.persist(event);
            id = event.getId();
        } while (id <= lastDate);
        return id;
    }

    // --- Dueño de la orden y pago único -------------------------------------------------------

    @Test void nobodyElsePaysTheOrderOrReadsItsReceipt() throws Exception {
        String code = acceptedOrder();
        mvc.perform(as(post(CHECKOUT + "/orders/" + code + "/pay"), stranger).content(VALID_CARD))
                .andExpect(status().isBadRequest());
        assertThat(orders.findByCode(code).orElseThrow().getStatus()).isEqualTo(PurchaseOrderStatus.ABIERTA);

        pay(code, VALID_CARD).andExpect(jsonPath("$.status").value("APROBADO"));
        mvc.perform(as(get(CHECKOUT + "/receipts/" + code), stranger))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.customerEmail").doesNotExist());
        mvc.perform(as(get(CHECKOUT + "/receipts/" + code), fixture.client()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.amount").value(50.00));
    }

    @Test void aPaidOrderIsNotChargedTwice() throws Exception {
        String code = acceptedOrder();
        pay(code, VALID_CARD).andExpect(jsonPath("$.status").value("APROBADO"));
        pay(code, VALID_CARD).andExpect(status().isBadRequest());
        assertThat(approvedPayments(code)).isEqualTo(1);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{\"method\":\"YAPE\"}",
            "{\"method\":\"YAPE\",\"yapePhoneNumber\":\"12345\",\"yapeOtp\":\"123456\"}",
            "{\"method\":\"YAPE\",\"yapePhoneNumber\":\"987654321\",\"yapeOtp\":\"1\"}",
            "{\"method\":\"TARJETA\"}",
            "{\"method\":\"TARJETA\",\"cardNumber\":\"4111\",\"cardExpiration\":\"12/30\",\"cardCvv\":\"123\"}"
    })
    void incompletePaymentDataNeverConfirmsTheBooking(String payment) throws Exception {
        String code = acceptedOrder();
        pay(code, payment).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("RECHAZADO"));
        assertThat(approvedPayments(code)).isZero();
        assertThat(bookings.findLockedByOrderId(orders.findByCode(code).orElseThrow().getId()).getFirst().getStatus())
                .isEqualTo(BookingStatus.ACEPTADA);
        mvc.perform(as(get(CHECKOUT + "/receipts/" + code), fixture.client())).andExpect(status().isNotFound());
    }

    // --- Avisos -------------------------------------------------------------------------------

    @Test void noticesAreReadOnlyByTheirOwner() throws Exception {
        acceptedOrder();
        String inbox = mvc.perform(as(get(NOTIFICATIONS + "/me"), fixture.client()))
                .andExpect(jsonPath("$.content", hasSize(2)))
                .andReturn().getResponse().getContentAsString();
        long notice = json.readTree(inbox).get("content").get(0).get("id").asLong();

        mvc.perform(as(get(NOTIFICATIONS + "/me"), stranger)).andExpect(jsonPath("$.content", hasSize(0)));
        mvc.perform(as(patch(NOTIFICATIONS + "/" + notice + "/read"), stranger)).andExpect(status().isNotFound());
        mvc.perform(as(patch(NOTIFICATIONS + "/me/read-all"), stranger)).andExpect(status().isNoContent());
        expectUnread(2);

        mvc.perform(as(patch(NOTIFICATIONS + "/" + notice + "/read"), fixture.client())).andExpect(status().isOk());
        expectUnread(1);
        mvc.perform(as(patch(NOTIFICATIONS + "/me/read-all"), fixture.client())).andExpect(status().isNoContent());
        expectUnread(0);
    }

    @Test void theInboxLimitsThePageSizeAndRequiresASession() throws Exception {
        mvc.perform(as(get(NOTIFICATIONS + "/me").param("size", "101"), stranger)).andExpect(status().isBadRequest());
        mvc.perform(as(get(NOTIFICATIONS + "/me").param("page", "-1"), stranger)).andExpect(status().isBadRequest());
        mvc.perform(get(NOTIFICATIONS + "/me")).andExpect(status().isUnauthorized());
    }

    private void expectUnread(int expected) throws Exception {
        em.flush();
        em.clear();
        mvc.perform(as(get(NOTIFICATIONS + "/me/unread-count"), fixture.client()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.count").value(expected));
    }

    private ResultActions orderSeats(String quantity) throws Exception {
        return order("{\"items\":[{\"itemType\":\"EVENTO\",\"referenceId\":" + fixture.occurrence().getId()
                + ",\"quantity\":" + quantity + "}]}");
    }

    private ResultActions order(String body) throws Exception {
        return mvc.perform(as(post(CHECKOUT + "/orders"), fixture.client()).content(body));
    }

    private String acceptedOrder() throws Exception {
        String code = json.readTree(orderSeats("2").andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString()).get("code").asText();
        var booking = bookings.findLockedByOrderId(orders.findByCode(code).orElseThrow().getId()).getFirst();
        professionalBookings.decide(fixture.professional().getId(), booking.getCode(),
                new Decision(BookingStatus.ACEPTADA, null));
        return code;
    }

    private ResultActions pay(String code, String body) throws Exception {
        return mvc.perform(as(post(CHECKOUT + "/orders/" + code + "/pay"), fixture.client()).content(body));
    }

    private long approvedPayments(String code) {
        return em.createQuery("select count(p) from Payment p where p.order.code = :code and p.status = :status", Long.class)
                .setParameter("code", code).setParameter("status", PaymentStatus.APROBADO).getSingleResult();
    }

    private static MockHttpServletRequestBuilder as(MockHttpServletRequestBuilder request, User who) {
        return request.contentType("application/json").with(user(new UserDetailsImpl(who.getId(), "test",
                "test@example.com", "", true, List.of(new SimpleGrantedAuthority("ROLE_USER")))));
    }
}
