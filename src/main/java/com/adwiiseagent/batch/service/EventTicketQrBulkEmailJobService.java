package com.adwiiseagent.batch.service;

import com.adwiiseagent.batch.domain.BatchJobExecution;
import com.adwiiseagent.batch.dto.EventTicketQrBulkEmailRequest;
import com.adwiiseagent.batch.dto.EventTicketQrBulkEmailResponse;
import com.adwiiseagent.batch.dto.TicketConfirmationEmailJobRequest;
import com.adwiiseagent.batch.service.TicketConfirmationEmailJobService.SendOutcome;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

/**
 * On-demand job: email QR ticket confirmations to all issued (COMPLETED / CONFIRMED / PAID)
 * ticket holders for one event. Reuses {@link TicketConfirmationEmailJobService#sendAllowingResend}.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class EventTicketQrBulkEmailJobService {

    private static final String JOB_NAME = "eventTicketQrBulkEmailJob";
    private static final String JOB_TYPE = "EVENT_TICKET_QR_BULK_EMAIL";

    private final BatchJobExecutionService batchJobExecutionService;
    private final TicketConfirmationEmailJobService ticketConfirmationEmailJobService;
    private final JdbcTemplate jdbcTemplate;

    public EventTicketQrBulkEmailResponse trigger(EventTicketQrBulkEmailRequest request) {
        String validationError = validate(request);
        if (validationError != null) {
            return EventTicketQrBulkEmailResponse.builder()
                .success(false)
                .status("FAILED")
                .jobId(request != null ? request.getJobId() : null)
                .eventId(request != null ? request.getEventId() : null)
                .tenantId(request != null ? request.getTenantId() : null)
                .message(validationError)
                .processedCount(0L)
                .successCount(0L)
                .failedCount(0L)
                .skippedCount(0L)
                .build();
        }

        if (!StringUtils.hasText(request.getJobId())) {
            request.setJobId(
                "event-ticket-qr-bulk-" +
                ZonedDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")) +
                "-" +
                request.getEventId()
            );
        }

        String parametersJson = String.format(
            "{\"jobId\":\"%s\",\"tenantId\":\"%s\",\"eventId\":%d,\"emailHostUrlPrefix\":\"%s\"}",
            request.getJobId(),
            request.getTenantId(),
            request.getEventId(),
            request.getEmailHostUrlPrefix().replace("\"", "")
        );

        BatchJobExecution execution = batchJobExecutionService.createJobExecution(
            JOB_NAME,
            JOB_TYPE,
            request.getTenantId(),
            "API",
            parametersJson
        );

        long estimated = countEligible(request.getEventId(), request.getTenantId());
        processAsync(execution.getId(), request);

        return EventTicketQrBulkEmailResponse.builder()
            .success(true)
            .status("STARTED")
            .jobId(request.getJobId())
            .jobExecutionId(execution.getId())
            .eventId(request.getEventId())
            .tenantId(request.getTenantId())
            .estimatedRecords(estimated)
            .message("Bulk QR ticket email job accepted for processing")
            .processedCount(0L)
            .successCount(0L)
            .failedCount(0L)
            .skippedCount(0L)
            .build();
    }

    @Async
    public void processAsync(Long executionId, EventTicketQrBulkEmailRequest request) {
        long processed = 0;
        long success = 0;
        long failed = 0;
        long skipped = 0;

        try {
            List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                """
                SELECT id, email
                FROM event_ticket_transaction
                WHERE event_id = ?
                  AND tenant_id = ?
                  AND UPPER(status) IN ('COMPLETED', 'CONFIRMED', 'PAID')
                  AND email IS NOT NULL
                  AND TRIM(email) <> ''
                ORDER BY id ASC
                """,
                request.getEventId(),
                request.getTenantId()
            );

            log.info(
                "Event ticket QR bulk email job {} — {} eligible tickets for event {} tenant {}",
                request.getJobId(),
                rows.size(),
                request.getEventId(),
                request.getTenantId()
            );

            for (Map<String, Object> row : rows) {
                processed++;
                Long transactionId = ((Number) row.get("id")).longValue();
                String email = row.get("email") == null ? null : row.get("email").toString().trim();
                if (email == null || email.isEmpty()) {
                    skipped++;
                    continue;
                }

                TicketConfirmationEmailJobRequest one = new TicketConfirmationEmailJobRequest();
                one.setTenantId(request.getTenantId());
                one.setEventId(request.getEventId());
                one.setTicketTransactionId(transactionId);
                one.setRecipientEmail(email);
                one.setEmailHostUrlPrefix(request.getEmailHostUrlPrefix());
                one.setTemplateId(request.getTemplateId());

                try {
                    SendOutcome outcome = ticketConfirmationEmailJobService.sendAllowingResend(one);
                    switch (outcome) {
                        case SENT -> success++;
                        case SKIPPED_UNSUBSCRIBED, SKIPPED_ALREADY_SENT -> skipped++;
                        case FAILED -> failed++;
                    }
                } catch (Exception e) {
                    failed++;
                    log.error(
                        "Bulk QR email failed for transaction {} ({}): {}",
                        transactionId,
                        email,
                        e.getMessage(),
                        e
                    );
                }
            }

            String message = String.format(
                "Bulk QR email finished. processed=%d success=%d failed=%d skipped=%d",
                processed,
                success,
                failed,
                skipped
            );
            batchJobExecutionService.completeJobExecution(
                executionId,
                failed > 0 && success == 0 ? "FAILED" : "COMPLETED",
                processed,
                success,
                failed,
                message
            );
            log.info("Event ticket QR bulk email job {} completed — {}", request.getJobId(), message);
        } catch (Exception e) {
            log.error("Event ticket QR bulk email job {} failed: {}", request.getJobId(), e.getMessage(), e);
            batchJobExecutionService.completeJobExecution(
                executionId,
                "FAILED",
                processed,
                success,
                failed + 1,
                e.getMessage()
            );
        }
    }

    private long countEligible(Long eventId, String tenantId) {
        Long count = jdbcTemplate.queryForObject(
            """
            SELECT COUNT(*)
            FROM event_ticket_transaction
            WHERE event_id = ?
              AND tenant_id = ?
              AND UPPER(status) IN ('COMPLETED', 'CONFIRMED', 'PAID')
              AND email IS NOT NULL
              AND TRIM(email) <> ''
            """,
            Long.class,
            eventId,
            tenantId
        );
        return count == null ? 0L : count;
    }

    private String validate(EventTicketQrBulkEmailRequest request) {
        if (request == null) {
            return "Request is required";
        }
        if (request.getEventId() == null) {
            return "eventId is required";
        }
        if (!StringUtils.hasText(request.getTenantId())) {
            return "tenantId is required";
        }
        if (!StringUtils.hasText(request.getEmailHostUrlPrefix())) {
            return "emailHostUrlPrefix is required";
        }
        return null;
    }
}
