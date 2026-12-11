package com.hean.consigueventas.oonabe.booking.service;

import com.hean.consigueventas.oonabe.booking.entity.EventBooking;
import com.hean.consigueventas.oonabe.booking.repository.EventBookingRepository;
import com.hean.consigueventas.oonabe.common.enums.BookingStatus;
import com.hean.consigueventas.oonabe.event.entity.EventOccurrence;
import com.hean.consigueventas.oonabe.notification.domain.NotificationType;
import com.hean.consigueventas.oonabe.notification.service.NotificationService;
import com.hean.consigueventas.oonabe.payment.domain.PurchaseOrderStatus;
import com.hean.consigueventas.oonabe.payment.entity.PurchaseOrder;
import com.hean.consigueventas.oonabe.payment.repository.PurchaseOrderRepository;
import com.hean.consigueventas.oonabe.user.entity.User;
import com.hean.consigueventas.oonabe.user.repository.UserRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Cancela las reservas vigentes cuando se cancela su evento o su fecha, y avisa a cada cliente.
 * Las fechas ya empezadas no se tocan. El dinero no se devuelve aquí: el cliente solicita el reembolso.
 */
@Service
@RequiredArgsConstructor
public class EventCancellationService {
    private static final Set<BookingStatus> ACTIVE =
            Set.of(BookingStatus.PENDIENTE, BookingStatus.ACEPTADA, BookingStatus.CONFIRMADA);

    private final EventBookingRepository bookings;
    private final PurchaseOrderRepository orders;
    private final UserRepository users;
    private final BookingTransitions transitions;
    private final NotificationService notifications;
    private final EntityManager entityManager;
    private final Clock clock;

    /** Quien llama debe cambiar el estado del evento o de la fecha después: aquí se recargan las fechas. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void cancelActiveBookings(List<EventOccurrence> occurrences, Long changedByUserId, String reason) {
        Instant now = clock.instant();
        List<EventOccurrence> upcoming = occurrences.stream().filter(o -> o.getStartsAt().isAfter(now)).toList();
        if (upcoming.isEmpty()) {
            return;
        }
        List<Long> ids = upcoming.stream().map(EventOccurrence::getId).sorted().toList();
        // Same locking order as payment: order(s), booking(s), occurrence(s).
        bookings.findOrderCodes(ids, ACTIVE).stream().map(orders::findLockedByCode).flatMap(Optional::stream)
                .forEach(order -> bookings.findLockedByOrderId(order.getId()));
        upcoming.stream().sorted(Comparator.comparing(EventOccurrence::getId))
                .forEach(o -> entityManager.refresh(o, LockModeType.PESSIMISTIC_WRITE));

        User changedBy = users.getReferenceById(changedByUserId);
        for (EventBooking booking : bookings.findLockedByOccurrences(ids, ACTIVE)) {
            PurchaseOrder order = booking.getOrderItem() == null ? null : booking.getOrderItem().getOrder();
            transitions.cancel(booking, order, changedBy, reason, PurchaseOrderStatus.CANCELADA, now);
            notifications.notifyCustomer(booking, NotificationType.EVENTO_CANCELADO);
        }
    }
}
