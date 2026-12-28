package com.clinicpilot.notification;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import jakarta.persistence.LockModeType;

/** Restricted to the current clinic by Hibernate and by row-level security. */
public interface NotificationRepository
        extends JpaRepository<Notification, UUID>, JpaSpecificationExecutor<Notification> {

    @Query("select n from Notification n join fetch n.patient where n.id in :ids order by n.scheduledAt")
    List<Notification> findWithPatientByIdIn(@Param("ids") Collection<UUID> ids);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select n from Notification n where n.id = :id")
    Optional<Notification> findForUpdate(@Param("id") UUID id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select n from Notification n where n.waMessageId = :waMessageId")
    Optional<Notification> findByWaMessageIdForUpdate(@Param("waMessageId") String waMessageId);

    /** True if the appointment already has a message of this type that has not been cancelled. */
    @Query("""
            select count(n) > 0 from Notification n
            where n.appointmentId = :appointmentId and n.type = :type
              and n.status <> com.clinicpilot.notification.NotificationStatus.CANCELLED
            """)
    boolean existsLive(@Param("appointmentId") UUID appointmentId, @Param("type") NotificationType type);

    /** Cancels the appointment's messages that have not gone out yet. Returns how many. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update Notification n
            set n.status = com.clinicpilot.notification.NotificationStatus.CANCELLED, n.errorMessage = :note
            where n.appointmentId = :appointmentId and n.type in :types
              and n.status = com.clinicpilot.notification.NotificationStatus.PENDING
            """)
    int cancelPending(@Param("appointmentId") UUID appointmentId,
                      @Param("types") Collection<NotificationType> types, @Param("note") String note);
}
