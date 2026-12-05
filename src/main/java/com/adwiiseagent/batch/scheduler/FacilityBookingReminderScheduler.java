package com.adwiiseagent.batch.scheduler;

import com.adwiiseagent.batch.dto.FacilityBookingNotificationEmailJobRequest;
import com.adwiiseagent.batch.service.BackendApiService;
import com.adwiiseagent.batch.service.FacilityBookingNotificationEmailJobService;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Daily: email requesters about CONFIRMED facility bookings starting in the next 24–48 hours.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class FacilityBookingReminderScheduler {

    private final BackendApiService backendApiService;
    private final FacilityBookingNotificationEmailJobService notificationEmailJobService;

    @Value("${batch.facility-booking-reminder.enabled:true}")
    private boolean enabled;

    @Scheduled(cron = "${batch.facility-booking-reminder.schedule-cron:0 0 8 * * *}")
    public void scheduledReminders() {
        if (!enabled) {
            log.debug("Facility booking reminder job is disabled, skipping");
            return;
        }
        runReminders();
    }

    public Map<String, Object> runReminders() {
        OffsetDateTime from = OffsetDateTime.now(ZoneOffset.UTC).plusHours(24);
        OffsetDateTime to = OffsetDateTime.now(ZoneOffset.UTC).plusHours(48);
        int sent = 0;
        int failed = 0;
        try {
            List<Map<String, Object>> bookings = backendApiService.listFacilityBookingsForReminder(
                from.toString(),
                to.toString()
            );
            for (Map<String, Object> row : bookings) {
                try {
                    FacilityBookingNotificationEmailJobRequest req = FacilityBookingNotificationEmailJobRequest.builder()
                        .tenantId(str(row.get("tenantId")))
                        .bookingId(longVal(row.get("id")))
                        .eventType("REMINDER")
                        .requesterName(str(row.get("requesterName")))
                        .requesterEmail(str(row.get("requesterEmail")))
                        .requesterPhone(str(row.get("requesterPhone")))
                        .organizationName(str(row.get("organizationName")))
                        .purpose(str(row.get("purpose")))
                        .facilitySpaceId(longVal(row.get("facilitySpaceId")))
                        .status(str(row.get("status")))
                        .quotedAmount(row.get("quotedAmount"))
                        .depositAmount(row.get("depositAmount"))
                        .currency(str(row.get("currency")))
                        .startAt(str(row.get("startAt")))
                        .endAt(str(row.get("endAt")))
                        .build();
                    var response = notificationEmailJobService.send(req);
                    if (Boolean.TRUE.equals(response.getSuccess())) {
                        sent++;
                    } else {
                        failed++;
                    }
                } catch (Exception ex) {
                    failed++;
                    log.warn("Facility reminder failed for row {}: {}", row.get("id"), ex.getMessage());
                }
            }
            Map<String, Object> result = new HashMap<>();
            result.put("from", from.toString());
            result.put("to", to.toString());
            result.put("candidates", bookings.size());
            result.put("sent", sent);
            result.put("failed", failed);
            log.info("Facility booking reminders finished: {}", result);
            return result;
        } catch (Exception e) {
            log.error("Facility booking reminders failed: {}", e.getMessage(), e);
            return Map.of("error", String.valueOf(e.getMessage()));
        }
    }

    private static String str(Object o) {
        return o == null ? null : String.valueOf(o);
    }

    private static Long longVal(Object o) {
        if (o == null) return null;
        if (o instanceof Number n) return n.longValue();
        try {
            return Long.parseLong(String.valueOf(o));
        } catch (Exception e) {
            return null;
        }
    }
}
