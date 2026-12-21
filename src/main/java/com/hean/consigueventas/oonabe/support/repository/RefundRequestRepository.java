package com.hean.consigueventas.oonabe.support.repository;

import com.hean.consigueventas.oonabe.support.entity.RefundRequest;
import jakarta.persistence.LockModeType;
import java.util.*;
import org.springframework.data.domain.*;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;

public interface RefundRequestRepository extends JpaRepository<RefundRequest, Long> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from RefundRequest r where r.id=:id")
    Optional<RefundRequest> lock(@Param("id") Long id);

    Optional<RefundRequest> findByTicketId(Long ticketId);

    List<RefundRequest> findByTransactionId(Long id);

    /** Órdenes cuyo pago ya se aprobó devolver por completo; una devolución parcial no cuenta. */
    @Query("""
            select p.order.id
            from RefundRequest r join r.transaction p
            where p.order.id in :orderIds
              and r.status in (com.hean.consigueventas.oonabe.support.enums.RefundStatus.APROBADO,
                               com.hean.consigueventas.oonabe.support.enums.RefundStatus.EN_PROCESAMIENTO,
                               com.hean.consigueventas.oonabe.support.enums.RefundStatus.PROCESADO)
            group by p.id, p.order.id, p.amount
            having sum(r.approvedAmount) >= p.amount
            """)
    Set<Long> findFullyRefundedOrderIds(@Param("orderIds") Collection<Long> orderIds);

    Page<RefundRequest> findByTicketUserId(Long id, Pageable pageable);
}
