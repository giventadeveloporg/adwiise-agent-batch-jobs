package com.adwiiseagent.batch.controller;

import com.adwiiseagent.batch.dto.BatchJobRequest;
import com.adwiiseagent.batch.dto.BatchJobResponse;
import com.adwiiseagent.batch.dto.ContactFormEmailJobRequest;
import com.adwiiseagent.batch.dto.ContactFormEmailJobResponse;
import com.adwiiseagent.batch.dto.PromotionTestEmailJobRequest;
import com.adwiiseagent.batch.dto.PromotionTestEmailJobResponse;
import com.adwiiseagent.batch.dto.StripeFeesTaxUpdateRequest;
import com.adwiiseagent.batch.dto.StripeFeesTaxUpdateResponse;
import com.adwiiseagent.batch.dto.ManualPaymentSummaryJobRequest;
import com.adwiiseagent.batch.dto.ManualPaymentSummaryJobResponse;
import com.adwiiseagent.batch.dto.ManualPaymentConfirmationEmailJobRequest;
import com.adwiiseagent.batch.dto.ManualPaymentConfirmationEmailJobResponse;
import com.adwiiseagent.batch.dto.FacilityManualPaymentConfirmationEmailJobRequest;
import com.adwiiseagent.batch.dto.ManualPaymentTicketEmailJobRequest;
import com.adwiiseagent.batch.dto.ManualPaymentTicketEmailJobResponse;
import com.adwiiseagent.batch.dto.TicketConfirmationEmailJobRequest;
import com.adwiiseagent.batch.dto.TicketConfirmationEmailJobResponse;
import com.adwiiseagent.batch.dto.StripeTicketBatchRefundRequest;
import com.adwiiseagent.batch.dto.StripeTicketBatchRefundResponse;
import com.adwiiseagent.batch.dto.EventTicketQrBulkEmailRequest;
import com.adwiiseagent.batch.dto.EventTicketQrBulkEmailResponse;
import com.adwiiseagent.batch.dto.DonationEmailJobRequest;
import com.adwiiseagent.batch.dto.DonationEmailJobResponse;
import com.adwiiseagent.batch.dto.DonationQrCodeJobRequest;
import com.adwiiseagent.batch.dto.DonationQrCodeJobResponse;
import com.adwiiseagent.batch.repository.EventTicketTransactionRepository;
import com.adwiiseagent.batch.service.BatchJobOrchestrationService;
import com.adwiiseagent.batch.service.DonationEmailJobService;
import com.adwiiseagent.batch.service.DonationQrCodeJobService;
import com.adwiiseagent.batch.service.ContactFormEmailJobService;
import com.adwiiseagent.batch.service.ManualPaymentSummaryJobService;
import com.adwiiseagent.batch.service.ManualPaymentConfirmationEmailJobService;
import com.adwiiseagent.batch.service.FacilityManualPaymentConfirmationEmailJobService;
import com.adwiiseagent.batch.service.ManualPaymentTicketEmailJobService;
import com.adwiiseagent.batch.service.TicketConfirmationEmailJobService;
import com.adwiiseagent.batch.dto.RetailSampleRunRequest;
import com.adwiiseagent.batch.service.PromotionTestEmailJobService;
import com.adwiiseagent.batch.service.RetailSampleRunService;
import com.adwiiseagent.batch.service.SearchTextBackfillService;
import com.adwiiseagent.batch.service.StripeFeesTaxUpdateService;
import com.adwiiseagent.batch.service.StripeTicketBatchRefundService;
import com.adwiiseagent.batch.service.EventTicketQrBulkEmailJobService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.bind.annotation.*;

import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;

/**
 * REST API controller for triggering batch jobs programmatically.
 * Allows the main backend application to trigger batch jobs.
 */
@RestController
@RequestMapping("/api/batch-jobs")
@RequiredArgsConstructor
@Slf4j
public class BatchJobController {

    private final BatchJobOrchestrationService batchJobOrchestrationService;
    private final StripeFeesTaxUpdateService stripeFeesTaxUpdateService;
    private final ContactFormEmailJobService contactFormEmailJobService;
    private final PromotionTestEmailJobService promotionTestEmailJobService;
    private final ManualPaymentSummaryJobService manualPaymentSummaryJobService;
    private final ManualPaymentConfirmationEmailJobService manualPaymentConfirmationEmailJobService;
    private final FacilityManualPaymentConfirmationEmailJobService facilityManualPaymentConfirmationEmailJobService;
    private final ManualPaymentTicketEmailJobService manualPaymentTicketEmailJobService;
    private final TicketConfirmationEmailJobService ticketConfirmationEmailJobService;
    private final StripeTicketBatchRefundService stripeTicketBatchRefundService;
    private final EventTicketQrBulkEmailJobService eventTicketQrBulkEmailJobService;
    private final DonationEmailJobService donationEmailJobService;
    private final DonationQrCodeJobService donationQrCodeJobService;
    private final RetailSampleRunService retailSampleRunService;
    private final SearchTextBackfillService searchTextBackfillService;
    private final EventTicketTransactionRepository transactionRepository;

    /**
     * Trigger subscription renewal batch job.
     */
    @PostMapping("/subscription-renewal")
    public ResponseEntity<BatchJobResponse> triggerSubscriptionRenewal(@RequestBody BatchJobRequest request) {
        try {
            log.info("Received request to trigger subscription renewal job for tenant: {}", request.getTenantId());

            BatchJobResponse response = batchJobOrchestrationService.runSubscriptionRenewalJob(
                request.getTenantId(),
                request.getBatchSize(),
                request.getMaxSubscriptions()
            );

            return ResponseEntity.ok(response);
        } catch (Exception e) {
            log.error("Failed to trigger subscription renewal job: {}", e.getMessage(), e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(BatchJobResponse.builder()
                    .success(false)
                    .message("Failed to trigger job: " + e.getMessage())
                    .build());
        }
    }

    /**
     * Trigger email batch job.
     */
    @PostMapping("/email")
    public ResponseEntity<BatchJobResponse> triggerEmailBatch(@RequestBody BatchJobRequest request) {
        try {
            log.info("Received request to trigger email batch job for tenant: {}, templateId: {}",
                request.getTenantId(), request.getTemplateId());

            BatchJobResponse response = batchJobOrchestrationService.runEmailBatchJob(
                request.getTenantId(),
                request.getBatchSize(),
                request.getMaxEmails(),
                request.getTemplateId(),
                request.getRecipientEmails(),
                request.getUserId(),
                request.getRecipientType()
            );

            return ResponseEntity.ok(response);
        } catch (Exception e) {
            log.error("Failed to trigger email batch job: {}", e.getMessage(), e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(BatchJobResponse.builder()
                    .success(false)
                    .message("Failed to trigger job: " + e.getMessage())
                    .build());
        }
    }

    /**
     * Trigger contact form email batch job.
     * Processes contact form submissions and sends emails asynchronously.
     */
    @PostMapping("/contact-form-email")
    public ResponseEntity<ContactFormEmailJobResponse> triggerContactFormEmail(
        @Valid @RequestBody ContactFormEmailJobRequest request
    ) {
        try {
            log.info("Received request to trigger contact form email job - tenantId: {}, senderEmail: {}, emailType: {}",
                request.getTenantId(),
                request.getSenderEmail(),
                request.getEmailType()
            );

            ContactFormEmailJobResponse response = contactFormEmailJobService.triggerContactFormEmailJob(request);

            if (Boolean.TRUE.equals(response.getSuccess())) {
                return ResponseEntity.accepted().body(response);
            } else {
                return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(response);
            }
        } catch (Exception e) {
            log.error("Failed to trigger contact form email job: {}", e.getMessage(), e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(ContactFormEmailJobResponse.builder()
                    .success(false)
                    .message("Failed to trigger job: " + e.getMessage())
                    .processedCount(0L)
                    .successCount(0L)
                    .failedCount(0L)
                    .build());
        }
    }

    /**
     * Trigger promotion test email job.
     * Sends a single email for a given promotion email template to a single recipient asynchronously.
     *
     * Mirrors the contact-form-email pattern: creates a BatchJobExecution and processes in the background.
     */
    @PostMapping("/promotion-test-email")
    public ResponseEntity<PromotionTestEmailJobResponse> triggerPromotionTestEmail(
        @Valid @RequestBody PromotionTestEmailJobRequest request
    ) {
        try {
            log.info(
                "Received request to trigger promotion test email job - tenantId: {}, templateId: {}, recipientEmail: {}",
                request.getTenantId(),
                request.getTemplateId(),
                request.getRecipientEmail()
            );

            PromotionTestEmailJobResponse response = promotionTestEmailJobService.triggerPromotionTestEmailJob(request);

            if (Boolean.TRUE.equals(response.getSuccess())) {
                return ResponseEntity.accepted().body(response);
            } else {
                return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(response);
            }
        } catch (Exception e) {
            log.error("Failed to trigger promotion test email job: {}", e.getMessage(), e);
            return ResponseEntity
                .status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(
                    PromotionTestEmailJobResponse
                        .builder()
                        .success(false)
                        .message("Failed to trigger job: " + e.getMessage())
                        .processedCount(0L)
                        .successCount(0L)
                        .failedCount(0L)
                        .build()
                );
        }
    }

    /**
     * Trigger Stripe fees and tax update batch job.
     * Supports both on-demand and scheduled execution.
     */
    @PostMapping("/stripe-fees-tax-update")
    public ResponseEntity<StripeFeesTaxUpdateResponse> triggerStripeFeesTaxUpdate(
        @RequestBody(required = false) StripeFeesTaxUpdateRequest request
    ) {
        try {
            // Handle null request body (empty JSON)
            if (request == null) {
                request = new StripeFeesTaxUpdateRequest();
            }

            // Validate request
            if (request.getStartDate() != null && request.getEndDate() != null) {
                if (request.getStartDate().isAfter(request.getEndDate())) {
                    return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                        .body(StripeFeesTaxUpdateResponse.builder()
                            .status("FAILED")
                            .message("startDate must be before or equal to endDate")
                            .build());
                }
            }

            String tenantId = request.getTenantId();
            Long eventId = request.getEventId();
            ZonedDateTime startDate = request.getStartDate();
            ZonedDateTime endDate = request.getEndDate();
            boolean forceUpdate = request.getForceUpdate() != null ? request.getForceUpdate() : false;
            boolean useDefaultDateRange = request.getUseDefaultDateRange() != null ? request.getUseDefaultDateRange() : false;

            // If useDefaultDateRange is true, calculate dates automatically (14-day delay logic)
            ZonedDateTime calculatedStartDate = startDate;
            ZonedDateTime calculatedEndDate = endDate;
            if (useDefaultDateRange) {
                ZonedDateTime now = ZonedDateTime.now();
                calculatedStartDate = now.withDayOfMonth(1).withHour(0).withMinute(0).withSecond(0).withNano(0);
                calculatedEndDate = now.minusDays(14).withHour(23).withMinute(59).withSecond(59).withNano(999999999);
            }

            // Provide default dates if null (to avoid PostgreSQL type inference issues)
            if (calculatedStartDate == null) {
                calculatedStartDate = ZonedDateTime.of(1970, 1, 1, 0, 0, 0, 0, java.time.ZoneId.systemDefault());
            }
            if (calculatedEndDate == null) {
                calculatedEndDate = ZonedDateTime.of(2099, 12, 31, 23, 59, 59, 999999999, java.time.ZoneId.systemDefault());
            }

            log.info("Received request to trigger Stripe fees and tax update job - tenantId: {}, eventId: {}, startDate: {}, endDate: {}, forceUpdate: {}, useDefaultDateRange: {}",
                tenantId, eventId, calculatedStartDate, calculatedEndDate, forceUpdate, useDefaultDateRange);

            // Convert ZonedDateTime to Timestamp for native query
            java.sql.Timestamp startTimestamp = java.sql.Timestamp.from(calculatedStartDate.toInstant());
            java.sql.Timestamp endTimestamp = java.sql.Timestamp.from(calculatedEndDate.toInstant());

            // Estimate number of records
            long estimatedRecords = 0;
            if (tenantId != null && !tenantId.isEmpty()) {
                estimatedRecords = transactionRepository.countTransactionsNeedingUpdate(
                    tenantId, eventId, forceUpdate, startTimestamp, endTimestamp
                );
            } else {
                // Estimate for all tenants (rough estimate)
                var tenantIds = transactionRepository.findDistinctTenantIds();
                for (String tid : tenantIds) {
                    estimatedRecords += transactionRepository.countTransactionsNeedingUpdate(
                        tid, eventId, forceUpdate, startTimestamp, endTimestamp
                    );
                }
            }

            // Generate job ID
            StringBuilder jobIdBuilder = new StringBuilder("stripe-fees-update-")
                .append(ZonedDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")));
            if (tenantId != null && !tenantId.isEmpty()) {
                jobIdBuilder.append("-").append(tenantId);
            }
            final String jobId = jobIdBuilder.toString();

            // Estimate completion time (rough estimate: 1 transaction per second with delays)
            final long finalEstimatedRecords = estimatedRecords;
            ZonedDateTime estimatedCompletion = ZonedDateTime.now().plusSeconds(finalEstimatedRecords * 2);

            // Start async processing
            stripeFeesTaxUpdateService.processStripeFeesAndTax(
                tenantId,
                eventId,
                calculatedStartDate,
                calculatedEndDate,
                forceUpdate,
                useDefaultDateRange
            )
                .thenAccept(stats -> {
                    log.info("Stripe fees and tax update job completed - jobId: {}, stats: {}", jobId, stats);
                })
                .exceptionally(ex -> {
                    log.error("Stripe fees and tax update job failed - jobId: {}", jobId, ex);
                    return null;
                });

            StripeFeesTaxUpdateResponse response = StripeFeesTaxUpdateResponse.builder()
                .jobId(jobId)
                .status("STARTED")
                .tenantId(tenantId)
                .startDate(calculatedStartDate)
                .endDate(calculatedEndDate)
                .forceUpdate(forceUpdate)
                .estimatedRecords(estimatedRecords)
                .estimatedCompletionTime(estimatedCompletion)
                .message("Batch job started successfully")
                .build();

            return ResponseEntity.status(HttpStatus.ACCEPTED).body(response);

        } catch (Exception e) {
            log.error("Failed to trigger Stripe fees and tax update job: {}", e.getMessage(), e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(StripeFeesTaxUpdateResponse.builder()
                    .status("FAILED")
                    .message("Failed to trigger job: " + e.getMessage())
                    .build());
        }
    }

    /**
     * Run the retail sample or inbox files now. Does not wait for the night schedule.
     */
    @PostMapping("/retail-sample-run")
    public ResponseEntity<?> triggerRetailSampleRun(@RequestBody(required = false) RetailSampleRunRequest request) {
        try {
            Map<String, Object> body = retailSampleRunService.run(request);
            return ResponseEntity.ok(body);
        } catch (RestClientResponseException ex) {
            log.error("Retail sample run failed: {}", ex.getResponseBodyAsString());
            return ResponseEntity.status(ex.getStatusCode()).body(ex.getResponseBodyAsString());
        } catch (Exception ex) {
            log.error("Retail sample run failed: {}", ex.getMessage(), ex);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(ex.getMessage());
        }
    }

    /**
     * Health check endpoint.
     */
    @GetMapping("/health")
    public ResponseEntity<String> health() {
        return ResponseEntity.ok("Batch Jobs Service is running");
    }

    /**
     * Trigger manual payment summary aggregation job.
     * Supports optional tenantId, eventId, and snapshotDate filters for on-demand runs.
     */
    @PostMapping("/manual-payment-summary")
    public ResponseEntity<ManualPaymentSummaryJobResponse> triggerManualPaymentSummary(
        @RequestBody(required = false) ManualPaymentSummaryJobRequest request
    ) {
        try {
            if (request == null) {
                request = new ManualPaymentSummaryJobRequest();
            }

            ManualPaymentSummaryJobService.ManualPaymentSummaryStats stats =
                manualPaymentSummaryJobService.runManualPaymentSummaryJob(
                    request.getTenantId(),
                    request.getEventId(),
                    request.getSnapshotDate(),
                    "API"
                );

            return ResponseEntity.accepted().body(
                ManualPaymentSummaryJobResponse.builder()
                    .success(true)
                    .message("Manual payment summary job accepted for processing")
                    .jobExecutionId(stats.jobExecutionId)
                    .tenantId(stats.tenantId)
                    .eventId(stats.eventId)
                    .snapshotDate(stats.snapshotDate)
                    .deletedRows(stats.deletedRows)
                    .insertedRows(stats.insertedRows)
                    .build()
            );
        } catch (Exception e) {
            log.error("Failed to trigger manual payment summary job: {}", e.getMessage(), e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(ManualPaymentSummaryJobResponse.builder()
                    .success(false)
                    .message("Failed to trigger job: " + e.getMessage())
                    .build());
        }
    }

    /**
     * Trigger manual payment confirmation email job.
     * Sends confirmation email immediately after payment request creation.
     */
    @PostMapping("/manual-payment-confirmation-email")
    public ResponseEntity<ManualPaymentConfirmationEmailJobResponse> triggerManualPaymentConfirmationEmail(
        @Valid @RequestBody ManualPaymentConfirmationEmailJobRequest request
    ) {
        try {
            log.info(
                "Received request to trigger manual payment confirmation email job - tenantId: {}, paymentRequestId: {}, recipientEmail: {}",
                request.getTenantId(),
                request.getPaymentRequestId(),
                request.getRecipientEmail()
            );

            ManualPaymentConfirmationEmailJobResponse response =
                manualPaymentConfirmationEmailJobService.triggerManualPaymentConfirmationEmailJob(request);

            if (Boolean.TRUE.equals(response.getSuccess())) {
                return ResponseEntity.accepted().body(response);
            } else {
                return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(response);
            }
        } catch (Exception e) {
            log.error("Failed to trigger manual payment confirmation email job: {}", e.getMessage(), e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(ManualPaymentConfirmationEmailJobResponse.builder()
                    .success(false)
                    .message("Failed to trigger job: " + e.getMessage())
                    .processedCount(0L)
                    .successCount(0L)
                    .failedCount(0L)
                    .build());
        }
    }

    @PostMapping("/facility-manual-payment-confirmation-email")
    public ResponseEntity<ManualPaymentConfirmationEmailJobResponse> triggerFacilityManualPaymentConfirmationEmail(
        @Valid @RequestBody FacilityManualPaymentConfirmationEmailJobRequest request
    ) {
        try {
            log.info(
                "Facility MP confirmation email - tenantId: {}, paymentRequestId: {}, recipientEmail: {}",
                request.getTenantId(),
                request.getPaymentRequestId(),
                request.getRecipientEmail()
            );
            ManualPaymentConfirmationEmailJobResponse response = facilityManualPaymentConfirmationEmailJobService.trigger(request);
            if (Boolean.TRUE.equals(response.getSuccess())) {
                return ResponseEntity.accepted().body(response);
            }
            return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(response);
        } catch (Exception e) {
            log.error("Failed to trigger facility MP confirmation email job: {}", e.getMessage(), e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(ManualPaymentConfirmationEmailJobResponse.builder()
                    .success(false)
                    .message("Failed to trigger job: " + e.getMessage())
                    .processedCount(0L)
                    .successCount(0L)
                    .failedCount(0L)
                    .build());
        }
    }

    /**
     * Trigger manual payment ticket email job.
     * Sends ticket email with QR code after admin confirms payment receipt.
     */
    @PostMapping("/manual-payment-ticket-email")
    public ResponseEntity<ManualPaymentTicketEmailJobResponse> triggerManualPaymentTicketEmail(
        @Valid @RequestBody ManualPaymentTicketEmailJobRequest request
    ) {
        try {
            log.info(
                "Received request to trigger manual payment ticket email job - tenantId: {}, ticketTransactionId: {}, recipientEmail: {}",
                request.getTenantId(),
                request.getTicketTransactionId(),
                request.getRecipientEmail()
            );

            ManualPaymentTicketEmailJobResponse response =
                manualPaymentTicketEmailJobService.triggerManualPaymentTicketEmailJob(request);

            if (Boolean.TRUE.equals(response.getSuccess())) {
                return ResponseEntity.accepted().body(response);
            } else {
                return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(response);
            }
        } catch (Exception e) {
            log.error("Failed to trigger manual payment ticket email job: {}", e.getMessage(), e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(ManualPaymentTicketEmailJobResponse.builder()
                    .success(false)
                    .message("Failed to trigger job: " + e.getMessage())
                    .processedCount(0L)
                    .successCount(0L)
                    .failedCount(0L)
                    .build());
        }
    }

    /**
     * Trigger the paid-ticket QR confirmation email.
     * The API keeps the public send-ticket-email URL and posts here.
     */
    @PostMapping("/ticket-confirmation-email")
    public ResponseEntity<TicketConfirmationEmailJobResponse> triggerTicketConfirmationEmail(
        @Valid @RequestBody TicketConfirmationEmailJobRequest request
    ) {
        try {
            log.info(
                "Received request to trigger ticket confirmation email job - tenantId: {}, eventId: {}, ticketTransactionId: {}, recipientEmail: {}",
                request.getTenantId(),
                request.getEventId(),
                request.getTicketTransactionId(),
                request.getRecipientEmail()
            );

            TicketConfirmationEmailJobResponse response = ticketConfirmationEmailJobService.trigger(request);
            if (Boolean.TRUE.equals(response.getSuccess())) {
                return ResponseEntity.accepted().body(response);
            }
            return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(response);
        } catch (Exception e) {
            log.error("Failed to trigger ticket confirmation email job: {}", e.getMessage(), e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(TicketConfirmationEmailJobResponse.builder()
                    .success(false)
                    .message("Failed to trigger job: " + e.getMessage())
                    .processedCount(0L)
                    .successCount(0L)
                    .failedCount(0L)
                    .build());
        }
    }

    /**
     * Trigger Stripe ticket batch refund job.
     * Processes eligible tickets for an event and creates Stripe refunds.
     */
    @PostMapping("/stripe-ticket-batch-refund")
    public ResponseEntity<StripeTicketBatchRefundResponse> triggerStripeTicketBatchRefund(
        @Valid @RequestBody StripeTicketBatchRefundRequest request
    ) {
        try {
            log.info(
                "Received request to trigger Stripe ticket batch refund job - jobId: {}, eventId: {}, tenantId: {}, startDate: {}, endDate: {}",
                request.getJobId(),
                request.getEventId(),
                request.getTenantId(),
                request.getStartDate(),
                request.getEndDate()
            );

            // Start async processing
            stripeTicketBatchRefundService.processBatchRefund(request)
                .thenAccept(response -> {
                    log.info("Stripe ticket batch refund job completed - jobId: {}, status: {}",
                        response.getJobId(), response.getStatus());
                })
                .exceptionally(ex -> {
                    log.error("Stripe ticket batch refund job failed - jobId: {}", request.getJobId(), ex);
                    return null;
                });

            // Return immediate response
            StripeTicketBatchRefundResponse immediateResponse = StripeTicketBatchRefundResponse.builder()
                .jobId(request.getJobId())
                .status("STARTED")
                .eventId(request.getEventId())
                .tenantId(request.getTenantId())
                .startDate(request.getStartDate())
                .endDate(request.getEndDate())
                .message("Batch refund job accepted for processing")
                .build();

            return ResponseEntity.status(HttpStatus.ACCEPTED).body(immediateResponse);

        } catch (Exception e) {
            log.error("Failed to trigger Stripe ticket batch refund job: {}", e.getMessage(), e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(StripeTicketBatchRefundResponse.builder()
                    .jobId(request != null ? request.getJobId() : null)
                    .status("FAILED")
                    .message("Failed to trigger job: " + e.getMessage())
                    .build());
        }
    }

    /**
     * Trigger bulk QR ticket email for all COMPLETED (issued) tickets on an event.
     * Admin tickets list uses this for pre-event / reminder QR blasts.
     */
    @PostMapping("/event-ticket-qr-bulk-email")
    public ResponseEntity<EventTicketQrBulkEmailResponse> triggerEventTicketQrBulkEmail(
        @Valid @RequestBody EventTicketQrBulkEmailRequest request
    ) {
        try {
            log.info(
                "Received request to trigger event ticket QR bulk email - jobId: {}, eventId: {}, tenantId: {}",
                request.getJobId(),
                request.getEventId(),
                request.getTenantId()
            );

            EventTicketQrBulkEmailResponse response = eventTicketQrBulkEmailJobService.trigger(request);
            if (Boolean.TRUE.equals(response.getSuccess())) {
                return ResponseEntity.accepted().body(response);
            }
            return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(response);
        } catch (Exception e) {
            log.error("Failed to trigger event ticket QR bulk email job: {}", e.getMessage(), e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(EventTicketQrBulkEmailResponse.builder()
                    .success(false)
                    .status("FAILED")
                    .jobId(request != null ? request.getJobId() : null)
                    .eventId(request != null ? request.getEventId() : null)
                    .tenantId(request != null ? request.getTenantId() : null)
                    .message("Failed to trigger job: " + e.getMessage())
                    .processedCount(0L)
                    .successCount(0L)
                    .failedCount(0L)
                    .skippedCount(0L)
                    .build());
        }
    }

    /**
     * Trigger donation email job.
     * Sends donation confirmation emails for donations that need them.
     * Triggered by API endpoint called from frontend after donation success.
     */
    @PostMapping("/donation-email")
    public ResponseEntity<DonationEmailJobResponse> triggerDonationEmail(
        @Valid @RequestBody DonationEmailJobRequest request
    ) {
        try {
            log.info(
                "Received request to trigger donation email job - donationId: {}, eventId: {}, tenantId: {}, recipientEmail: {}",
                request.getDonationId(),
                request.getEventId(),
                request.getTenantId(),
                request.getRecipientEmail()
            );

            DonationEmailJobResponse response = donationEmailJobService.triggerDonationEmailJob(request);

            if (Boolean.TRUE.equals(response.getSuccess())) {
                return ResponseEntity.accepted().body(response);
            } else {
                return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(response);
            }
        } catch (Exception e) {
            log.error("Failed to trigger donation email job: {}", e.getMessage(), e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(DonationEmailJobResponse.builder()
                    .success(false)
                    .message("Failed to trigger job: " + e.getMessage())
                    .processedCount(0L)
                    .successCount(0L)
                    .failedCount(0L)
                    .build());
        }
    }

    /**
     * Trigger donation QR code job.
     * Generates QR codes for donations that need them.
     * Triggered by API endpoint called from frontend after donation success.
     */
    @PostMapping("/donation-qrcode")
    public ResponseEntity<DonationQrCodeJobResponse> triggerDonationQrCode(
        @Valid @RequestBody DonationQrCodeJobRequest request
    ) {
        try {
            log.info(
                "Received request to trigger donation QR code job - donationId: {}, eventId: {}, tenantId: {}",
                request.getDonationId(),
                request.getEventId(),
                request.getTenantId()
            );

            DonationQrCodeJobResponse response = donationQrCodeJobService.triggerDonationQrCodeJob(request);

            if (Boolean.TRUE.equals(response.getSuccess())) {
                return ResponseEntity.accepted().body(response);
            } else {
                return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(response);
            }
        } catch (Exception e) {
            log.error("Failed to trigger donation QR code job: {}", e.getMessage(), e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(DonationQrCodeJobResponse.builder()
                    .success(false)
                    .message("Failed to trigger job: " + e.getMessage())
                    .processedCount(0L)
                    .successCount(0L)
                    .failedCount(0L)
                    .build());
        }
    }

    /**
     * Backfill search_text (and optional OCR) for events, gallery albums, focus groups, sponsors.
     * Idempotent — safe to re-run. OCR only when batch.search-text-backfill.ocr-enabled=true.
     */
    @PostMapping("/search-text-backfill")
    public ResponseEntity<BatchJobResponse> triggerSearchTextBackfill() {
        try {
            log.info("Received request to trigger search-text backfill job");
            SearchTextBackfillService.BackfillResult result = searchTextBackfillService.runBackfill();
            return ResponseEntity.ok(
                BatchJobResponse.builder()
                    .success(result.errors().isEmpty())
                    .message(
                        "structuredUpdates=" +
                        result.structuredUpdates() +
                        ", ocrUpdates=" +
                        result.ocrUpdates() +
                        (result.errors().isEmpty() ? "" : ", errors=" + result.errors())
                    )
                    .build()
            );
        } catch (Exception e) {
            log.error("Failed to run search-text backfill: {}", e.getMessage(), e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(BatchJobResponse.builder()
                    .success(false)
                    .message("Failed to run search-text backfill: " + e.getMessage())
                    .build());
        }
    }
}




