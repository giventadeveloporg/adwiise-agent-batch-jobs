package com.adwiiseagent.batch.controller;

import com.adwiiseagent.batch.dto.AppointmentNotificationEmailJobRequest;
import com.adwiiseagent.batch.dto.ContactFormEmailJobResponse;
import com.adwiiseagent.batch.scheduler.AppointmentReconcileScheduler;
import com.adwiiseagent.batch.service.AppointmentNotificationEmailJobService;
import jakarta.validation.Valid;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/**
 * Appointment booking jobs for personal profile sites (the owner's own Calendly).
 */
@RestController
@RequestMapping("/api/batch-jobs")
@RequiredArgsConstructor
@Slf4j
public class AppointmentBatchController {

    private final AppointmentNotificationEmailJobService appointmentNotificationEmailJobService;
    private final AppointmentReconcileScheduler appointmentReconcileScheduler;

    /** Emails the site owner about a booking, a cancellation or a reschedule. Called by adwiise-agent-service. */
    @PostMapping("/appointment-notification-email")
    public ResponseEntity<ContactFormEmailJobResponse> appointmentNotificationEmail(
        @Valid @RequestBody AppointmentNotificationEmailJobRequest request
    ) {
        log.info(
            "Appointment email requested - tenantId: {}, appointmentId: {}, eventType: {}",
            request.getTenantId(),
            request.getAppointmentId(),
            request.getEventType()
        );
        ContactFormEmailJobResponse response = appointmentNotificationEmailJobService.send(request);
        return Boolean.TRUE.equals(response.getSuccess())
            ? ResponseEntity.accepted().body(response)
            : ResponseEntity.status(HttpStatus.BAD_REQUEST).body(response);
    }

    /** Runs the nightly Calendly reconcile now. */
    @PostMapping("/appointment-reconcile")
    public ResponseEntity<Map<String, Object>> appointmentReconcile() {
        return ResponseEntity.ok(appointmentReconcileScheduler.reconcile());
    }
}
