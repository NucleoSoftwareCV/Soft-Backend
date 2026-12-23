package com.hean.consigueventas.oonabe.booking;

import com.hean.consigueventas.oonabe.auth.security.UserDetailsImpl;
import com.hean.consigueventas.oonabe.booking.dto.ProfessionalBookingDtos.Decision;
import com.hean.consigueventas.oonabe.booking.entity.EventBooking;
import com.hean.consigueventas.oonabe.booking.repository.EventBookingRepository;
import com.hean.consigueventas.oonabe.booking.service.ProfessionalBookingService;
import com.hean.consigueventas.oonabe.common.enums.BookingStatus;
import com.hean.consigueventas.oonabe.common.enums.EventModality;
import com.hean.consigueventas.oonabe.event.entity.MeetingLink;
import com.hean.consigueventas.oonabe.payment.dto.PaymentProcessRequestDto;
import com.hean.consigueventas.oonabe.payment.entity.Payment;
import com.hean.consigueventas.oonabe.payment.repository.PurchaseOrderRepository;
import com.hean.consigueventas.oonabe.payment.service.PaymentService;
import com.hean.consigueventas.oonabe.support.entity.RefundRequest;
import com.hean.consigueventas.oonabe.support.entity.SupportTicket;
import com.hean.consigueventas.oonabe.support.enums.RefundStatus;
import com.hean.consigueventas.oonabe.support.enums.TicketCategory;
import com.hean.consigueventas.oonabe.user.entity.User;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** El enlace de la reunión solo le llega a quien tiene la reserva confirmada de un evento online. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class MyBookingMeetingLinkIntegrationTest {
    private static final String MEETING = "https://zoom.us/j/solo-asistentes";

    @Autowired EntityManager em;
    @Autowired MockMvc mvc;
    @Autowired PaymentService payments;
    @Autowired ProfessionalBookingService professionalBookings;
    @Autowired EventBookingRepository bookings;
    @Autowired PurchaseOrderRepository orders;

    private BookingFixtures.Fixture fixture;
    private String orderCode;
    private EventBooking booking;

    @BeforeEach void requestedBookingOfAnOnlineEvent() {
        fixture = BookingFixtures.create(em, "meeting");
        MeetingLink link = new MeetingLink();
        link.setEventOccurrence(fixture.occurrence());
        link.setPlatform("ZOOM");
        link.setMeetingUrl(MEETING);
        em.persist(link);
        fixture.occurrence().setMeetingLink(link);
        orderCode = payments.createOrder(fixture.client().getId(),
                ProfessionalBookingIntegrationTest.checkout(fixture.occurrence().getId())).getCode();
        booking = bookings.findLockedByOrderId(orders.findByCode(orderCode).orElseThrow().getId()).getFirst();
    }

    @Test void theLinkArrivesOnlyOnceTheBookingIsPaid() throws Exception {
        assertThat(booking.getStatus()).isEqualTo(BookingStatus.PENDIENTE);
        expectNoLink();

        accept();
        assertThat(booking.getStatus()).isEqualTo(BookingStatus.ACEPTADA);
        expectNoLink();

        pay();
        myBookings(fixture.client())
                .andExpect(jsonPath("$[0].status").value("CONFIRMADA"))
                .andExpect(jsonPath("$[0].refunded").value(false))
                .andExpect(jsonPath("$[0].meetingUrl").value(MEETING));
    }

    @ParameterizedTest
    @EnumSource(value = BookingStatus.class, names = "CONFIRMADA", mode = EnumSource.Mode.EXCLUDE)
    void anyOtherStatusHasNoLink(BookingStatus other) throws Exception {
        booking.setStatus(other);
        expectNoLink();
    }

    @ParameterizedTest
    @EnumSource(value = EventModality.class, names = "ONLINE", mode = EnumSource.Mode.EXCLUDE)
    void anEventThatIsNotOnlineHasNoLink(EventModality modality) throws Exception {
        confirm();
        fixture.occurrence().getEvent().setModality(modality);
        expectNoLink();
    }

    @Test void aConfirmedBookingWithoutLinkYetGetsNull() throws Exception {
        confirm();
        fixture.occurrence().setMeetingLink(null);
        expectNoLink();
    }

    @ParameterizedTest
    @EnumSource(value = RefundStatus.class, names = {"APROBADO", "EN_PROCESAMIENTO", "PROCESADO"})
    void aFullyRefundedBookingLosesTheLinkEvenIfItStaysConfirmed(RefundStatus refund) throws Exception {
        confirm();
        refund(refund, "50.00");
        assertThat(booking.getStatus()).isEqualTo(BookingStatus.CONFIRMADA);
        expectNoLink();
        myBookings(fixture.client()).andExpect(jsonPath("$[0].refunded").value(true));
    }

    @ParameterizedTest
    @EnumSource(value = RefundStatus.class, names = {"SOLICITADO", "EN_EVALUACION", "RECHAZADO", "ERROR"})
    void aRefundThatWasNotGrantedKeepsTheLink(RefundStatus refund) throws Exception {
        confirm();
        refund(refund, refund == RefundStatus.ERROR ? "50.00" : null);
        expectLink();
    }

    @Test void aPartialRefundKeepsTheLink() throws Exception {
        confirm();
        refund(RefundStatus.APROBADO, "10.00");
        expectLink();
    }

    @Test void nobodyElseGetsTheLink() throws Exception {
        confirm();
        User other = BookingFixtures.create(em, "meeting-other").client();
        myBookings(other).andExpect(content().string(not(containsString(MEETING))));
        mvc.perform(get(UnifiedBookingFlowIntegrationTest.MY_BOOKINGS)).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/events/{id}", fixture.occurrence().getEvent().getId()))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString(MEETING))));
    }

    private void accept() {
        professionalBookings.decide(fixture.professional().getId(), booking.getCode(),
                new Decision(BookingStatus.ACEPTADA, null));
    }

    private void pay() {
        PaymentProcessRequestDto yape = new PaymentProcessRequestDto();
        yape.setMethod("YAPE");
        yape.setYapePhoneNumber("987654321");
        yape.setYapeOtp("123456");
        assertThat(payments.processPayment(orderCode, yape).getStatus()).isEqualTo("APROBADO");
    }

    private void confirm() {
        accept();
        pay();
    }

    private void refund(RefundStatus status, String approvedAmount) {
        Payment payment = em.createQuery("select p from Payment p where p.order.code = :code", Payment.class)
                .setParameter("code", orderCode).getSingleResult();
        assertThat(payment.getAmount()).isEqualByComparingTo("50.00");
        SupportTicket ticket = new SupportTicket();
        ticket.setTicketNumber("T-MEETING");
        ticket.setUser(fixture.client());
        ticket.setCategory(TicketCategory.REEMBOLSOS);
        ticket.setSubject("Reembolso");
        ticket.setDescription("Prueba");
        ticket.setPayment(payment);
        em.persist(ticket);
        RefundRequest request = new RefundRequest();
        request.setTicket(ticket);
        request.setTransaction(payment);
        request.setReason("Prueba");
        request.setRequestedAmount(new BigDecimal("50.00"));
        request.setApprovedAmount(approvedAmount == null ? null : new BigDecimal(approvedAmount));
        request.setStatus(status);
        em.persist(request);
    }

    private ResultActions myBookings(User who) throws Exception {
        em.flush();
        em.clear();
        var principal = new UserDetailsImpl(who.getId(), "test", "test@example.com", "", true,
                List.of(new SimpleGrantedAuthority("ROLE_USER")));
        ResultActions result = mvc.perform(get(UnifiedBookingFlowIntegrationTest.MY_BOOKINGS).with(user(principal)))
                .andExpect(status().isOk());
        booking = em.find(EventBooking.class, booking.getId());
        return result;
    }

    private void expectLink() throws Exception {
        myBookings(fixture.client()).andExpect(jsonPath("$[0].meetingUrl").value(MEETING));
    }

    private void expectNoLink() throws Exception {
        myBookings(fixture.client())
                .andExpect(jsonPath("$[0].code").value(booking.getCode()))
                .andExpect(jsonPath("$[0].meetingUrl").value(nullValue()))
                .andExpect(content().string(not(containsString(MEETING))));
    }
}