package com.hean.consigueventas.oonabe.booking.repository;

import com.hean.consigueventas.oonabe.booking.entity.EventBooking;
import com.hean.consigueventas.oonabe.common.enums.BookingStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.time.Instant;
import com.hean.consigueventas.oonabe.common.enums.BookingStatus;
import com.hean.consigueventas.oonabe.common.enums.EventOccurrenceStatus;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.Optional;

@Repository
public interface EventBookingRepository extends JpaRepository<EventBooking, Long>, JpaSpecificationExecutor<EventBooking> {
    interface OwnedReference {
        Long getId();
        Long getOccurrenceId();
        String getOrderCode();
    }

    @Query("""
            select b.id as id, b.occurrence.id as occurrenceId, o.code as orderCode
            from EventBooking b left join b.orderItem i left join i.order o
            where b.code = :code and b.occurrence.event.specialist.user.id = :userId
            """)
    Optional<OwnedReference> findOwnedReference(@Param("code") String code, @Param("userId") Long userId);

    @Query("""
            select b.id as id, b.occurrence.id as occurrenceId, o.code as orderCode
            from EventBooking b left join b.orderItem i left join i.order o
            where b.code = :code and b.customer.user.id = :userId
            """)
    Optional<OwnedReference> findCustomerReference(@Param("code") String code, @Param("userId") Long userId);

    @Query("""
            select b.id as id, b.occurrence.id as occurrenceId, o.code as orderCode
            from EventBooking b left join b.orderItem i left join i.order o
            where b.code = :code
            """)
    Optional<OwnedReference> findReferenceByCode(@Param("code") String code);

    @EntityGraph(attributePaths = {"customer", "customer.user", "occurrence", "occurrence.event"})
    @Query("select b from EventBooking b where b.code = :code and b.occurrence.event.specialist.user.id = :userId")
    Optional<EventBooking> findOwnedByCode(@Param("code") String code, @Param("userId") Long userId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select b from EventBooking b where b.code = :code and b.occurrence.event.specialist.user.id = :userId")
    Optional<EventBooking> findOwnedLockedByCode(@Param("code") String code, @Param("userId") Long userId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select b from EventBooking b where b.code = :code")
    Optional<EventBooking> findLockedByCode(@Param("code") String code);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select b from EventBooking b where b.orderItem.order.id = :orderId order by b.id")
    List<EventBooking> findLockedByOrderId(@Param("orderId") Long orderId);

    @Query("""
            select b.code from EventBooking b left join b.orderItem i left join i.order o
            where b.status in :held
              and (coalesce(b.expiresAt, b.occurrence.startsAt) < :now or o.expiresAt < :now)
            """)
    List<String> findCodesWithExpiredHolds(@Param("now") Instant now, @Param("held") Collection<BookingStatus> held);

    @Query("""
            select distinct o.code from EventBooking b join b.orderItem i join i.order o
            where b.occurrence.id in :occurrenceIds and b.status in :statuses
            order by o.code
            """)
    List<String> findOrderCodes(@Param("occurrenceIds") Collection<Long> occurrenceIds,
            @Param("statuses") Collection<BookingStatus> statuses);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select b from EventBooking b where b.occurrence.id in :occurrenceIds and b.status in :statuses order by b.id")
    List<EventBooking> findLockedByOccurrences(@Param("occurrenceIds") Collection<Long> occurrenceIds,
            @Param("statuses") Collection<BookingStatus> statuses);

    boolean existsByCustomerIdAndOccurrenceIdAndStatusIn(Long customerId, Long occurrenceId, Collection<BookingStatus> statuses);

    @Override
    @EntityGraph(attributePaths = {"customer", "occurrence", "occurrence.event"})
    Page<EventBooking> findAll(Specification<EventBooking> spec, Pageable pageable);

    Optional<EventBooking> findByCode(String code);

    @EntityGraph(attributePaths = {"orderItem", "orderItem.order", "occurrence", "occurrence.event", "occurrence.location", "occurrence.location.city", "occurrence.meetingLink"})
    List<EventBooking> findByCustomer_User_IdOrderByCreatedAtDesc(Long userId);
    @Query("""
        select (count(b) > 0) from EventBooking b
        where b.occurrence.event.id = :eventId
          and b.customer.user.id = :userId
          and b.status in :statuses
          and b.occurrence.status <> :cancelled
          and b.occurrence.endsAt <= :now
        """)
    boolean hasCompletedEventReservation(
            @Param("eventId") Long eventId,
            @Param("userId") Long userId,
            @Param("statuses") List<BookingStatus> statuses,
            @Param("cancelled") EventOccurrenceStatus cancelled,
            @Param("now") Instant now);

    @Query("""
        select (count(b) > 0) from EventBooking b
        where b.occurrence.event.specialist.id = :specialistId
          and b.customer.user.id = :userId
          and b.status in :statuses
          and b.occurrence.status <> :cancelled
          and b.occurrence.endsAt <= :now
        """)
    boolean hasFinishedEventWithSpecialist(
            @Param("specialistId") Long specialistId,
            @Param("userId") Long userId,
            @Param("statuses") List<BookingStatus> statuses,
            @Param("cancelled") EventOccurrenceStatus cancelled,
            @Param("now") Instant now);
}
