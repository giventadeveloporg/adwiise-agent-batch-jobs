package com.adwiiseagent.batch.scheduler;

import com.adwiiseagent.batch.service.BackendApiService;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Nightly safety net for appointment booking: asks adwiise-agent-service to copy every connected Calendly account's
 * bookings (repairs missed webhooks) and to mark past appointments COMPLETED.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class AppointmentReconcileScheduler {

    private final BackendApiService backendApiService;

    @Value("${batch.appointment-reconcile.enabled:true}")
    private boolean enabled;

    @Scheduled(cron = "${batch.appointment-reconcile.schedule-cron:0 0 3 * * *}")
    public void scheduledReconcile() {
        if (!enabled) {
            log.debug("Appointment reconcile job is disabled, skipping");
            return;
        }
        reconcile();
    }

    public Map<String, Object> reconcile() {
        try {
            Map<String, Object> result = backendApiService.reconcileCalendlyBookings();
            log.info("Appointment reconcile finished: {}", result);
            return result;
        } catch (Exception e) {
            log.error("Appointment reconcile failed: {}", e.getMessage(), e);
            return Map.of("error", String.valueOf(e.getMessage()));
        }
    }
}
