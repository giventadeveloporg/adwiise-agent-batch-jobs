package com.adwiiseagent.batch.controller;

import com.adwiiseagent.batch.dto.ContactFormEmailJobResponse;
import com.adwiiseagent.batch.dto.FacilityBookingNotificationEmailJobRequest;
import com.adwiiseagent.batch.scheduler.FacilityBookingReminderScheduler;
import com.adwiiseagent.batch.service.FacilityBookingNotificationEmailJobService;
import jakarta.validation.Valid;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/batch-jobs")
@RequiredArgsConstructor
@Slf4j
public class FacilityBookingBatchController {

    private final FacilityBookingNotificationEmailJobService facilityBookingNotificationEmailJobService;
    private final FacilityBookingReminderScheduler facilityBookingReminderScheduler;

    @PostMapping("/facility-booking-notification-email")
    public ResponseEntity<ContactFormEmailJobResponse> facilityBookingNotificationEmail(
        @Valid @RequestBody FacilityBookingNotificationEmailJobRequest request
    ) {
        log.info(
            "Facility booking email requested - tenantId: {}, bookingId: {}, eventType: {}",
            request.getTenantId(),
            request.getBookingId(),
            request.getEventType()
        );
        ContactFormEmailJobResponse response = facilityBookingNotificationEmailJobService.send(request);
        return Boolean.TRUE.equals(response.getSuccess())
            ? ResponseEntity.accepted().body(response)
            : ResponseEntity.status(HttpStatus.BAD_REQUEST).body(response);
    }

    @PostMapping("/facility-booking-reminders")
    public ResponseEntity<Map<String, Object>> facilityBookingReminders() {
        return ResponseEntity.ok(facilityBookingReminderScheduler.runReminders());
    }
}
