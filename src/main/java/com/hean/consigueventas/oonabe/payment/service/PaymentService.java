package com.hean.consigueventas.oonabe.payment.service;

import com.hean.consigueventas.oonabe.campaign.dto.CampaignDtos.EntrySummary;
import com.hean.consigueventas.oonabe.campaign.service.CampaignEntryService;
import com.hean.consigueventas.oonabe.common.enums.EventOccurrenceStatus;
import com.hean.consigueventas.oonabe.common.enums.EventModality;
import com.hean.consigueventas.oonabe.common.enums.EventStatus;
import com.hean.consigueventas.oonabe.common.enums.PurchaseItemType;
import com.hean.consigueventas.oonabe.common.exception.BusinessLogicException;
import com.hean.consigueventas.oonabe.common.exception.ResourceNotFoundException;
import com.hean.consigueventas.oonabe.event.entity.Event;
import com.hean.consigueventas.oonabe.event.entity.EventOccurrence;
import com.hean.consigueventas.oonabe.event.repository.EventOccurrenceRepository;
import com.hean.consigueventas.oonabe.event.repository.EventRepository;
import com.hean.consigueventas.oonabe.notification.domain.NotificationType;
import com.hean.consigueventas.oonabe.notification.service.NotificationService;
import com.hean.consigueventas.oonabe.oneToOneSession.entity.OneToOneService;
import com.hean.consigueventas.oonabe.oneToOneSession.repository.OneToOneServiceRepository;
import com.hean.consigueventas.oonabe.payment.domain.DigitalReceiptStatus;
import com.hean.consigueventas.oonabe.payment.domain.PaymentStatus;
import com.hean.consigueventas.oonabe.payment.domain.PurchaseOrderStatus;
import com.hean.consigueventas.oonabe.payment.entity.DigitalReceipt;
import com.hean.consigueventas.oonabe.payment.entity.Payment;
import com.hean.consigueventas.oonabe.payment.entity.PurchaseOrder;
import com.hean.consigueventas.oonabe.payment.entity.PurchaseOrderItem;
import com.hean.consigueventas.oonabe.payment.dto.*;
import com.hean.consigueventas.oonabe.payment.repository.DigitalReceiptRepository;
import com.hean.consigueventas.oonabe.payment.repository.PaymentRepository;
import com.hean.consigueventas.oonabe.payment.repository.PurchaseOrderItemRepository;
import com.hean.consigueventas.oonabe.payment.repository.PurchaseOrderRepository;
import com.hean.consigueventas.oonabe.profileCliente.entity.CustomerProfile;
import com.hean.consigueventas.oonabe.support.repository.RefundRequestRepository;
import com.hean.consigueventas.oonabe.user.entity.User;
import com.hean.consigueventas.oonabe.user.repository.TemporaryCustomerProfileRepository;
import com.hean.consigueventas.oonabe.user.repository.UserRepository;
import com.hean.consigueventas.oonabe.booking.entity.EventBooking;
import com.hean.consigueventas.oonabe.booking.entity.SessionBooking;
import com.hean.consigueventas.oonabe.booking.repository.SessionBookingRepository;
import com.hean.consigueventas.oonabe.booking.exception.BookingConflictException;
import com.hean.consigueventas.oonabe.booking.entity.EventAttendee;
import com.hean.consigueventas.oonabe.booking.repository.EventBookingRepository;
import com.hean.consigueventas.oonabe.booking.repository.EventAttendeeRepository;
import com.hean.consigueventas.oonabe.booking.repository.BookingStatusHistoryRepository;
import com.hean.consigueventas.oonabe.booking.entity.BookingStatusHistory;
import com.hean.consigueventas.oonabe.booking.service.BookingTransitions;
import com.hean.consigueventas.oonabe.common.enums.BookingStatus;
import com.hean.consigueventas.oonabe.common.enums.AttendanceStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.BinaryOperator;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class PaymentService {

    /** Una fecha admite una sola reserva activa por cliente; las canceladas permiten volver a solicitar. */
    private static final Set<BookingStatus> ACTIVE =
            Set.of(BookingStatus.PENDIENTE, BookingStatus.ACEPTADA, BookingStatus.CONFIRMADA);

    private final PurchaseOrderRepository purchaseOrderRepository;
    private final PurchaseOrderItemRepository purchaseOrderItemRepository;
    private final PaymentRepository paymentRepository;
    private final DigitalReceiptRepository digitalReceiptRepository;
    private final TemporaryCustomerProfileRepository customerProfileRepository;
    private final UserRepository userRepository;
    private final EventOccurrenceRepository eventOccurrenceRepository;
    private final EventRepository eventRepository;
    private final OneToOneServiceRepository oneToOneServiceRepository;
    private final EventBookingRepository eventBookingRepository;
    private final SessionBookingRepository sessionBookingRepository;
    private final EventAttendeeRepository eventAttendeeRepository;
    private final BookingStatusHistoryRepository bookingStatusHistoryRepository;
    private final RefundRequestRepository refundRequestRepository;
    private final CampaignEntryService campaignEntryService;
    private final BookingTransitions bookingTransitions;
    private final NotificationService notificationService;
    private final Clock clock;

    /**
     * Las cuentas creadas fuera del registro (semillas, administración) no tienen perfil de cliente;
     * se crea al reservar por primera vez para no bloquear la solicitud.
     */
    private CustomerProfile findOrCreateCustomerProfile(Long userId, String billingName) {
        User user = userRepository.findLockedById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("Usuario no encontrado: " + userId));
        return customerProfileRepository.findByUserId(userId)
                .orElseGet(() -> createCustomerProfile(user, billingName));
    }

    private CustomerProfile createCustomerProfile(User user, String billingName) {
        String fullName = billingName == null || billingName.isBlank() ? user.getUsername() : billingName.trim();
        if (fullName == null || fullName.isBlank()) {
            String email = user.getEmail();
            int separator = email.indexOf('@');
            fullName = separator > 0 ? email.substring(0, separator) : email;
        }
        int space = fullName.indexOf(' ');
        String firstName = space > 0 ? fullName.substring(0, space) : fullName;
        String lastName = space > 0 ? fullName.substring(space + 1).trim() : "";
        if (firstName.length() > 100 || lastName.length() > 100) {
            throw new IllegalArgumentException("El nombre y los apellidos no pueden superar 100 caracteres cada uno.");
        }
        CustomerProfile profile = new CustomerProfile();
        profile.setUser(user);
        profile.setFirstNames(firstName);
        profile.setLastNames(lastName);
        return customerProfileRepository.save(profile);
    }

    @Transactional
    public CheckoutResponseDto createOrder(Long customerUserId, CheckoutRequestDto checkoutRequest) {
        CustomerProfile customer = customerProfileRepository.findByUserId(customerUserId)
                .orElseGet(() -> findOrCreateCustomerProfile(customerUserId, checkoutRequest.getBillingName()));

        PurchaseOrder order = new PurchaseOrder();
        order.setCode("ORD-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase());
        order.setCustomer(customer);
        order.setStatus(PurchaseOrderStatus.ABIERTA);
        order.setSubtotal(BigDecimal.ZERO);
        order.setTotalDiscount(BigDecimal.ZERO);
        order.setTotalAmount(BigDecimal.ZERO);
        // Sin vencimiento al crear: la solicitud espera la aceptación del profesional y el plazo
        // de pago empieza al aceptarla (ver ProfessionalBookingService).
        order.setCurrency("PEN");

        order = purchaseOrderRepository.save(order);

        List<CheckoutResponseItemDto> responseItems = new ArrayList<>();
        BigDecimal totalSubtotal = BigDecimal.ZERO;

        // Hold occurrence locks in a deterministic order for the entire checkout.
        checkoutRequest.getItems().stream()
                .filter(i -> i.getItemType() == PurchaseItemType.EVENTO)
                .map(CheckoutItemDto::getReferenceId).distinct().sorted()
                .forEach(id -> eventOccurrenceRepository.findLockedById(id));

        for (CheckoutItemDto itemDto : checkoutRequest.getItems()) {
            PurchaseOrderItem item = new PurchaseOrderItem();
            item.setOrder(order);
            item.setItemType(itemDto.getItemType());
            item.setReferenceId(itemDto.getReferenceId());
            item.setQuantity(itemDto.getQuantity());

            if (itemDto.getItemType() == PurchaseItemType.EVENTO) {
                // Primero intentamos buscar como EventOccurrence (para reservas)
                EventOccurrence occurrence = eventOccurrenceRepository.findById(itemDto.getReferenceId()).orElse(null);
                if (occurrence != null) {
                    Event event = occurrence.getEvent();
                    item.setUnitPrice(event.getPriceFrom() != null ? event.getPriceFrom() : BigDecimal.ZERO);
                    item.setDescription("Entrada para evento: " + event.getTitle());
                    order.setCurrency(event.getCurrency() != null ? event.getCurrency() : "PEN");
                } else {
                    // Fallback directo a Event
                    Event event = eventRepository.findById(itemDto.getReferenceId())
                            .orElseThrow(() -> new ResourceNotFoundException("No se encontró el evento u ocurrencia con ID: " + itemDto.getReferenceId()));
                    item.setUnitPrice(event.getPriceFrom() != null ? event.getPriceFrom() : BigDecimal.ZERO);
                    item.setDescription("Entrada para evento: " + event.getTitle());
                    order.setCurrency(event.getCurrency() != null ? event.getCurrency() : "PEN");
                }
            } else if (itemDto.getItemType() == PurchaseItemType.SESION) {
                OneToOneService service = oneToOneServiceRepository.findById(itemDto.getReferenceId())
                        .orElseThrow(() -> new ResourceNotFoundException("No se encontró la sesión 1:1 con ID: " + itemDto.getReferenceId()));
                item.setUnitPrice(service.getPrice() != null ? service.getPrice() : BigDecimal.ZERO);
                item.setDescription("Sesión 1:1: " + service.getTitle());
                order.setCurrency(service.getCurrency() != null ? service.getCurrency() : "PEN");
            } else {
                throw new BusinessLogicException("Tipo de ítem no válido: " + itemDto.getItemType());
            }

            item.setTotalAmount(item.getUnitPrice().multiply(BigDecimal.valueOf(item.getQuantity())));
            item = purchaseOrderItemRepository.save(item);

            if (item.getItemType() == PurchaseItemType.EVENTO) {
                EventOccurrence occurrence = eventOccurrenceRepository.findById(item.getReferenceId()).orElse(null);
                if (occurrence != null) {
                    if (occurrence.getEvent().getStatus() != EventStatus.PUBLICADO
                            || occurrence.getStatus() != EventOccurrenceStatus.PROGRAMADA
                            || !occurrence.getStartsAt().isAfter(Instant.now())) {
                        throw new BusinessLogicException("Esta fecha ya no está disponible para reservar.");
                    }
                    if (eventBookingRepository.existsByCustomerIdAndOccurrenceIdAndStatusIn(customer.getId(), occurrence.getId(), ACTIVE)) {
                        throw new BookingConflictException("Ya tienes una reserva activa para esta fecha.");
                    }
                    if (occurrence.getReservedSpots() + item.getQuantity() > occurrence.getCapacity()) {
                        throw new BusinessLogicException("No hay suficientes plazas disponibles para la sesión elegida.");
                    }
                    occurrence.setReservedSpots(occurrence.getReservedSpots() + item.getQuantity());
                    eventOccurrenceRepository.save(occurrence);

                    EventBooking booking = new EventBooking();
                    booking.setCode("BKG-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase());
                    booking.setOrderItem(item);
                    booking.setCustomer(customer);
                    booking.setOccurrence(occurrence);
                    booking.setQuantity(item.getQuantity());
                    booking.setUnitPrice(item.getUnitPrice());
                    booking.setTotalAmount(item.getTotalAmount());
                    booking.setCurrency(order.getCurrency());
                    booking.setStatus(BookingStatus.PENDIENTE);
                    booking.setCreatedAt(Instant.now());
                    // Sin respuesta del profesional, la plaza se retiene hasta que empiece el evento.
                    booking.setExpiresAt(occurrence.getStartsAt());
                    eventBookingRepository.save(booking);
                    notificationService.notifyCustomer(booking, NotificationType.SOLICITUD_ENVIADA);
                    notificationService.notifyProfessional(booking, NotificationType.NUEVA_SOLICITUD);

                    if (itemDto.getAttendees() != null && !itemDto.getAttendees().isEmpty()) {
                        for (com.hean.consigueventas.oonabe.payment.dto.AttendeeDto attendeeDto : itemDto.getAttendees()) {
                            EventAttendee attendee = new EventAttendee();
                            attendee.setEventBooking(booking);
                            attendee.setAttendeeName(attendeeDto.getName() + " " + (attendeeDto.getLastName() != null ? attendeeDto.getLastName() : ""));
                            attendee.setAttendeeEmail(attendeeDto.getEmail());
                            attendee.setAttendanceStatus(AttendanceStatus.PENDIENTE);
                            attendee.setRegisteredBy(customer.getUser());
                            attendee.setRegisteredAt(Instant.now());
                            eventAttendeeRepository.save(attendee);
                        }
                    } else {
                        EventAttendee attendee = new EventAttendee();
                        attendee.setEventBooking(booking);
                        attendee.setAttendeeName(customer.getFirstNames() + " " + customer.getLastNames());
                        attendee.setAttendeeEmail(customer.getUser().getEmail());
                        attendee.setAttendeePhone(customer.getPhone());
                        attendee.setAttendanceStatus(AttendanceStatus.PENDIENTE);
                        attendee.setRegisteredBy(customer.getUser());
                        attendee.setRegisteredAt(Instant.now());
                        eventAttendeeRepository.save(attendee);
                    }
                }
            }

            totalSubtotal = totalSubtotal.add(item.getTotalAmount());

            responseItems.add(new CheckoutResponseItemDto(
                    item.getReferenceId(),
                    item.getItemType(),
                    item.getDescription(),
                    item.getQuantity(),
                    item.getUnitPrice(),
                    item.getTotalAmount()
            ));
        }

        order.setSubtotal(totalSubtotal);
        order.setTotalAmount(totalSubtotal.subtract(order.getTotalDiscount()));
        order = purchaseOrderRepository.save(order);

        CheckoutResponseDto response = new CheckoutResponseDto();
        response.setCode(order.getCode());
        response.setSubtotal(order.getSubtotal());
        response.setTotalDiscount(order.getTotalDiscount());
        response.setTotalAmount(order.getTotalAmount());
        response.setCurrency(order.getCurrency());
        response.setStatus(order.getStatus());
        response.setItems(responseItems);

        return response;
    }

    /**
     * Orden de pago de una cita 1:1 aceptada por el profesional. Se paga igual que una reserva de evento
     * (Visa o Yape) y al aprobarse el pago la cita queda confirmada.
     */
    @Transactional
    public PurchaseOrderItem openAppointmentOrder(SessionBooking booking) {
        PurchaseOrder order = new PurchaseOrder();
        order.setCode("ORD-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase());
        order.setCustomer(booking.getCustomer());
        order.setStatus(PurchaseOrderStatus.ABIERTA);
        order.setSubtotal(booking.getPrice());
        order.setTotalDiscount(BigDecimal.ZERO);
        order.setTotalAmount(booking.getPrice());
        order.setCurrency(booking.getCurrency() != null ? booking.getCurrency() : "PEN");
        order = purchaseOrderRepository.save(order);

        PurchaseOrderItem item = new PurchaseOrderItem();
        item.setOrder(order);
        item.setItemType(PurchaseItemType.SESION);
        item.setReferenceId(booking.getService().getId());
        item.setQuantity((short) 1);
        item.setUnitPrice(booking.getPrice());
        item.setTotalAmount(booking.getPrice());
        item.setDescription("Sesión 1:1: " + booking.getService().getTitle());
        return purchaseOrderItemRepository.save(item);
    }

    @Transactional
    public PaymentResponseDto processPayment(String orderCode, PaymentProcessRequestDto request) {
        PurchaseOrder order = purchaseOrderRepository.findLockedByCode(orderCode)
                .orElseThrow(() -> new ResourceNotFoundException("No se encontró la orden con código: " + orderCode));

        List<SessionBooking> orderAppointments = sessionBookingRepository.findLockedByOrderId(order.getId());
        if (orderAppointments.stream().anyMatch(b -> b.getStatus() == BookingStatus.CANCELADA)) {
            throw new BookingConflictException("La cita fue cancelada y su orden ya no se puede pagar.");
        }
        if (orderAppointments.stream().anyMatch(b -> b.getStatus() != BookingStatus.ACEPTADA)
                && order.getStatus() == PurchaseOrderStatus.ABIERTA) {
            throw new BookingConflictException("El profesional aún no ha aceptado la cita.");
        }
        if (orderAppointments.stream().anyMatch(b -> b.getExpiresAt() != null
                && b.getExpiresAt().isBefore(clock.instant()))) {
            throw new BookingConflictException("El plazo de pago de la cita ha vencido.");
        }

        List<EventBooking> orderBookings = eventBookingRepository.findLockedByOrderId(order.getId());
        orderBookings.stream().map(b -> b.getOccurrence().getId()).distinct().sorted()
                .forEach(id -> eventOccurrenceRepository.findLockedById(id));
        if (order.getStatus() == PurchaseOrderStatus.CANCELADA
                && orderBookings.stream().anyMatch(b -> b.getStatus() == BookingStatus.CANCELADA)) {
            throw new BookingConflictException("La reserva fue cancelada y su orden ya no se puede pagar.");
        }
        Set<Long> rejectedItemIds = orderBookings.stream()
                .filter(b -> b.getStatus() == BookingStatus.CANCELADA && b.getOrderItem() != null)
                .map(b -> b.getOrderItem().getId())
                .collect(Collectors.toSet());

        if (order.getStatus() != PurchaseOrderStatus.ABIERTA) {
            throw new BusinessLogicException("La orden de compra ya no está abierta. Estado actual: " + order.getStatus());
        }

        if (order.getExpiresAt() != null && order.getExpiresAt().isBefore(Instant.now())) {
            order.setStatus(PurchaseOrderStatus.EXPIRADA);
            purchaseOrderRepository.save(order);
            throw new BusinessLogicException("La orden de compra ha expirado.");
        }

        if (orderBookings.stream().anyMatch(b -> b.getStatus() == BookingStatus.PENDIENTE)) {
            throw new BookingConflictException("El profesional aún no ha aceptado la reserva.");
        }
        Instant now = clock.instant();
        if (orderBookings.stream().anyMatch(b -> b.getStatus() == BookingStatus.ACEPTADA
                && b.getExpiresAt() != null && b.getExpiresAt().isBefore(now))) {
            throw new BookingConflictException("El plazo de pago de la reserva ha vencido.");
        }

        Payment payment = new Payment();
        payment.setOrder(order);
        payment.setProvider(request.getMethod().toUpperCase());
        payment.setAmount(order.getTotalAmount());
        payment.setCurrency(order.getCurrency());

        boolean approved = false;
        String errorMessage = null;

        if (request.getMethod().equalsIgnoreCase("YAPE")) {
            String phone = request.getYapePhoneNumber();
            String otp = request.getYapeOtp();
            if (phone == null || phone.replaceAll("[^0-9]", "").length() != 9 || otp == null || otp.replaceAll("[^0-9]", "").length() != 6) {
                errorMessage = "Simulación: Celular Yape debe tener 9 dígitos numéricos y el OTP debe tener 6 dígitos numéricos.";
            } else {
                approved = true;
            }
        } else if (request.getMethod().equalsIgnoreCase("TARJETA")) {
            String card = request.getCardNumber();
            if (card == null || card.replaceAll("[^0-9]", "").length() < 13 || request.getCardCvv() == null || request.getCardExpiration() == null) {
                errorMessage = "Simulación: Datos de tarjeta de crédito/débito incompletos o incorrectos.";
            } else if (card.replaceAll("[^0-9]", "").endsWith("4444")) {
                errorMessage = "Simulación: Transacción rechazada por fondos insuficientes o rechazo bancario.";
            } else {
                approved = true;
            }
        } else {
            throw new BusinessLogicException("Método de pago no soportado: " + request.getMethod());
        }

        if (approved) {
            payment.setStatus(PaymentStatus.APROBADO);
            payment.setExternalReference("TX-" + UUID.randomUUID().toString().substring(0, 12).toUpperCase());
            payment.setProcessedAt(Instant.now());
            payment = paymentRepository.save(payment);

            order.setStatus(PurchaseOrderStatus.PAGADA);
            order.setPaidAt(Instant.now());
            purchaseOrderRepository.save(order);

            // Generar el comprobante de pago digital
            DigitalReceipt receipt = new DigitalReceipt();
            receipt.setPayment(payment);
            receipt.setNumber("REC-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase());
            receipt.setCustomerName(order.getCustomer().getFirstNames() + " " + order.getCustomer().getLastNames());
            receipt.setCustomerEmail(order.getCustomer().getUser().getEmail());

            // Rejected bookings were already removed from the order total; they are neither confirmed nor billed.
            List<PurchaseOrderItem> items = purchaseOrderItemRepository.findByOrderIdOrderByIdAsc(order.getId()).stream()
                    .filter(i -> !rejectedItemIds.contains(i.getId()))
                    .toList();

            List<EventBooking> confirmedBookings = new ArrayList<>();
            for (EventBooking booking : orderBookings) {
                if (booking.getStatus() != BookingStatus.ACEPTADA) continue;
                booking.setExpiresAt(null);
                bookingTransitions.changeStatus(booking, BookingStatus.CONFIRMADA, order.getCustomer().getUser(), null, now);
                eventBookingRepository.save(booking);
                confirmedBookings.add(booking);
                notificationService.notifyCustomer(booking, NotificationType.RESERVA_CONFIRMADA);
                notificationService.notifyProfessional(booking, NotificationType.PAGO_COMPLETADO);
            }
            for (SessionBooking appointment : orderAppointments) {
                appointment.setStatus(BookingStatus.CONFIRMADA);
                appointment.setExpiresAt(null);
                notificationService.notifyCustomer(appointment, NotificationType.CITA_PAGO_CONFIRMADO);
                notificationService.notifyProfessional(appointment, NotificationType.CITA_PAGO_COMPLETADO);
            }
            // Same transaction as the payment: an entry exists only if the payment is committed.
            List<EntrySummary> campaignEntries =
                    campaignEntryService.registerForConfirmedBookings(confirmedBookings, order.getPaidAt());

            StringBuilder descBuilder = new StringBuilder("Compra en Oona:\n");
            for (PurchaseOrderItem item : items) {
                descBuilder.append("- ").append(item.getQuantity()).append("x ").append(item.getDescription()).append("\n");
            }
            receipt.setPurchaseDescription(descBuilder.toString().trim());
            receipt.setAmount(order.getTotalAmount());
            receipt.setCurrency(order.getCurrency());
            receipt.setStatus(DigitalReceiptStatus.VALIDO);
            receipt.setIssuedAt(Instant.now());

            digitalReceiptRepository.save(receipt);

            return new PaymentResponseDto("APROBADO", payment.getExternalReference(), null, campaignEntries);
        } else {
            payment.setStatus(PaymentStatus.RECHAZADO);
            payment.setErrorMessage(errorMessage);
            paymentRepository.save(payment);

            return new PaymentResponseDto("RECHAZADO", null, errorMessage);
        }
    }

    @Transactional(readOnly = true)
    public DigitalReceiptDto getDigitalReceipt(String orderCode) {
        DigitalReceipt receipt = digitalReceiptRepository.findByOrderCode(orderCode)
                .orElseThrow(() -> new ResourceNotFoundException("No se encontró el recibo digital para la orden: " + orderCode));

        DigitalReceiptDto dto = new DigitalReceiptDto();
        dto.setNumber(receipt.getNumber());
        dto.setCustomerName(receipt.getCustomerName());
        dto.setCustomerEmail(receipt.getCustomerEmail());
        dto.setPurchaseDescription(receipt.getPurchaseDescription());
        dto.setAmount(receipt.getAmount());
        dto.setCurrency(receipt.getCurrency());
        dto.setIssuedAt(receipt.getIssuedAt());

        return dto;
    }

    @Transactional(readOnly = true)
    public List<MyBookingResponseDto> getMyBookings(Long userId) {
        List<EventBooking> bookings = eventBookingRepository.findByCustomer_User_IdOrderByCreatedAtDesc(userId);
        List<Long> cancelledIds = bookings.stream()
                .filter(b -> b.getStatus() == BookingStatus.CANCELADA)
                .map(EventBooking::getId)
                .toList();
        // Latest cancellation entry per booking: who cancelled it and why.
        Map<Long, BookingStatusHistory> cancellations = cancelledIds.isEmpty() ? Map.of()
                : bookingStatusHistoryRepository.findByBookingTypeAndNewStatusAndBookingIdIn(
                        PurchaseItemType.EVENTO, BookingStatus.CANCELADA.name(), cancelledIds).stream()
                .collect(Collectors.toMap(BookingStatusHistory::getBookingId, h -> h,
                        BinaryOperator.maxBy(Comparator.comparing(BookingStatusHistory::getCreatedAt))));
        List<Long> confirmedOrderIds = bookings.stream()
                .filter(b -> b.getStatus() == BookingStatus.CONFIRMADA && b.getOrderItem() != null)
                .map(b -> b.getOrderItem().getOrder().getId())
                .toList();
        // Aprobar un reembolso no cambia el estado de la reserva: hay que consultarlo aparte.
        Set<Long> refundedOrderIds = confirmedOrderIds.isEmpty() ? Set.of()
                : refundRequestRepository.findFullyRefundedOrderIds(confirmedOrderIds);
        return bookings.stream()
                .map(b -> toMyBookingResponse(b, cancellations.get(b.getId()), userId,
                        b.getOrderItem() != null && refundedOrderIds.contains(b.getOrderItem().getOrder().getId())))
                .toList();
    }

    private MyBookingResponseDto toMyBookingResponse(EventBooking booking, BookingStatusHistory cancellation, Long userId,
                                                     boolean refunded) {
        EventOccurrence occurrence = booking.getOccurrence();
        Event event = occurrence.getEvent();

        MyBookingResponseDto dto = new MyBookingResponseDto();
        dto.setCode(booking.getCode());
        if (booking.getOrderItem() != null) {
            dto.setOrderCode(booking.getOrderItem().getOrder().getCode());
        }
        dto.setOccurrenceId(occurrence.getId());
        dto.setPaymentDeadline(booking.getStatus() == BookingStatus.ACEPTADA ? booking.getExpiresAt() : null);
        dto.setStatus(booking.getStatus());
        dto.setQuantity(booking.getQuantity());
        dto.setTotalAmount(booking.getTotalAmount());
        dto.setCurrency(booking.getCurrency());
        dto.setCreatedAt(booking.getCreatedAt());
        dto.setEventId(event.getId());
        dto.setEventTitle(event.getTitle());
        dto.setOccurrenceStartsAt(occurrence.getStartsAt());
        dto.setModality(event.getModality());
        dto.setRefunded(refunded);
        if (booking.getStatus() == BookingStatus.CONFIRMADA && !refunded
                && event.getModality() == EventModality.ONLINE && occurrence.getMeetingLink() != null) {
            dto.setMeetingUrl(occurrence.getMeetingLink().getMeetingUrl());
        }
        if (occurrence.getLocation() != null) {
            dto.setLocationName(occurrence.getLocation().getName());
            dto.setCityName(occurrence.getLocation().getCity() != null
                    ? occurrence.getLocation().getCity().getName()
                    : null);
        }
        if (cancellation != null) {
            dto.setCancelledAt(booking.getCancelledAt() != null ? booking.getCancelledAt() : cancellation.getCreatedAt());
            dto.setCancellationCause(BookingTransitions.cancellationCause(cancellation, userId));
            dto.setCancellationReason(cancellation.getReason());
        }
        return dto;
    }
}
