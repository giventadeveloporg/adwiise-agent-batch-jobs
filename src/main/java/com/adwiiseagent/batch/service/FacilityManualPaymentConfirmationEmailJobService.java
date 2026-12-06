package com.adwiiseagent.batch.service;

import com.adwiiseagent.batch.domain.BatchJobExecution;
import com.adwiiseagent.batch.domain.TenantEmailAddress;
import com.adwiiseagent.batch.domain.enumeration.TenantEmailType;
import com.adwiiseagent.batch.dto.FacilityManualPaymentConfirmationEmailJobRequest;
import com.adwiiseagent.batch.dto.ManualPaymentConfirmationEmailJobResponse;
import com.adwiiseagent.batch.repository.TenantEmailAddressRepository;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

/**
 * Sends confirmation email after a facility manual payment request is created.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class FacilityManualPaymentConfirmationEmailJobService {

    private final BatchJobExecutionService batchJobExecutionService;
    private final TenantEmailAddressRepository tenantEmailAddressRepository;
    private final EmailService emailService;
    private final EmailContentBuilderService emailContentBuilderService;

    public ManualPaymentConfirmationEmailJobResponse trigger(FacilityManualPaymentConfirmationEmailJobRequest request) {
        if (request.getTenantId() == null || request.getTenantId().isBlank()) {
            return fail("Tenant ID is required");
        }
        if (request.getPaymentRequestId() == null) {
            return fail("Payment request ID is required");
        }
        if (request.getRecipientEmail() == null || request.getRecipientEmail().isBlank()) {
            return fail("Recipient email is required");
        }

        String parametersJson = String.format(
            "{\"paymentRequestId\":%d,\"facilitySpaceId\":%s,\"facilityBookingId\":%s,\"tenantId\":\"%s\",\"recipientEmail\":\"%s\"}",
            request.getPaymentRequestId(),
            request.getFacilitySpaceId(),
            request.getFacilityBookingId(),
            request.getTenantId(),
            request.getRecipientEmail()
        );

        BatchJobExecution execution = batchJobExecutionService.createJobExecution(
            "facilityManualPaymentConfirmationEmailJob",
            "FACILITY_MANUAL_PAYMENT_CONFIRMATION_EMAIL",
            request.getTenantId(),
            "API",
            parametersJson
        );

        processAsync(execution.getId(), request);

        return ManualPaymentConfirmationEmailJobResponse.builder()
            .success(true)
            .message("Facility manual payment confirmation email job accepted for processing")
            .jobExecutionId(execution.getId())
            .processedCount(0L)
            .successCount(0L)
            .failedCount(0L)
            .build();
    }

    @Async
    protected void processAsync(Long executionId, FacilityManualPaymentConfirmationEmailJobRequest request) {
        long processedCount = 0L;
        long successCount = 0L;
        long failedCount = 0L;
        try {
            String fromAddress = resolveFromEmail(request.getTenantId());
            if (fromAddress == null || fromAddress.isEmpty()) {
                failedCount = 1L;
                batchJobExecutionService.completeJobExecution(
                    executionId,
                    "FAILED",
                    processedCount,
                    successCount,
                    failedCount,
                    "No FROM address configured for tenant"
                );
                return;
            }

            String ref = request.getTransactionReference() != null
                ? request.getTransactionReference()
                : "FAC-MP-" + request.getPaymentRequestId();
            String space = request.getSpaceName() != null ? request.getSpaceName() : "Facility rental";
            String subject = String.format("Facility deposit payment request - %s - %s", space, ref);
            String bodyHtml = buildBody(request, ref);

            processedCount = 1L;
            emailService.sendEmail(fromAddress, null, request.getRecipientEmail(), subject, bodyHtml, true);
            successCount = 1L;
            batchJobExecutionService.completeJobExecution(executionId, "COMPLETED", processedCount, successCount, failedCount, null);
        } catch (Exception e) {
            log.error("Facility MP confirmation email failed for execution {}: {}", executionId, e.getMessage(), e);
            failedCount = 1L;
            batchJobExecutionService.completeJobExecution(
                executionId,
                "FAILED",
                processedCount,
                successCount,
                failedCount,
                e.getMessage()
            );
        }
    }

    private String buildBody(FacilityManualPaymentConfirmationEmailJobRequest request, String ref) {
        String name = request.getRecipientName() != null ? request.getRecipientName() : "Guest";
        String methodLabel = manualPaymentMethodLabel(request.getPaymentMethod());
        String amountText = formatAmount(request.getAmount(), request.getCurrency());
        StringBuilder sb = new StringBuilder();
        sb.append("<p>Hello ").append(escape(name)).append(",</p>");
        sb.append("<p>We received your facility deposit payment request <strong>")
            .append(escape(ref))
            .append("</strong>.</p>");
        if (request.getSpaceName() != null) {
            sb.append("<p><strong>Space:</strong> ").append(escape(request.getSpaceName())).append("</p>");
        }
        if (request.getSpaceAddressText() != null && !request.getSpaceAddressText().isBlank()) {
            sb.append("<p><strong>Location:</strong> ").append(escape(request.getSpaceAddressText().trim())).append("</p>");
        }
        if (request.getFacilityBookingId() != null) {
            sb.append("<p><strong>Booking:</strong> #").append(request.getFacilityBookingId()).append("</p>");
        }
        if (request.getBookingStartAt() != null && !request.getBookingStartAt().isBlank()) {
            sb.append("<p><strong>Start:</strong> ").append(escape(request.getBookingStartAt())).append("</p>");
        }
        if (request.getBookingEndAt() != null && !request.getBookingEndAt().isBlank()) {
            sb.append("<p><strong>End:</strong> ").append(escape(request.getBookingEndAt())).append("</p>");
        }
        sb.append("<p><strong>Amount due:</strong> ").append(escape(amountText)).append("</p>");
        sb.append("<p><strong>Payment method you chose:</strong> ").append(escape(methodLabel)).append("</p>");
        if (request.getPaymentHandle() != null && !request.getPaymentHandle().isBlank()) {
            sb.append("<p><strong>Pay to / handle:</strong> ").append(escape(request.getPaymentHandle())).append("</p>");
        }
        if (request.getPaymentInstructions() != null && !request.getPaymentInstructions().isBlank()) {
            sb.append("<p><strong>Instructions:</strong><br/>")
                .append(escape(request.getPaymentInstructions()).replace("\n", "<br/>"))
                .append("</p>");
        }
        sb.append("<p>Please send payment via <strong>")
            .append(escape(methodLabel))
            .append("</strong> using the details above. After you send payment, an organizer will mark it received and confirm your booking.</p>");
        sb.append("<p>Thank you.</p>");

        String headerUrl = emailContentBuilderService.resolveFacilityOrTenantEmailHeaderImageUrl(
            request.getFacilitySpaceId(),
            request.getTenantId()
        );
        return emailContentBuilderService.wrapTransactionalEmailHtml(headerUrl, sb.toString(), request.getTenantId());
    }

    private static String formatAmount(java.math.BigDecimal amount, String currency) {
        if (amount == null) {
            return "0.00";
        }
        String cur = currency != null && !currency.isBlank() ? currency.trim().toUpperCase() : "USD";
        return String.format("%s %.2f", cur, amount);
    }

    private static String manualPaymentMethodLabel(String code) {
        if (code == null || code.isBlank()) {
            return "the selected method";
        }
        return switch (code.trim().toUpperCase()) {
            case "ZELLE_MANUAL" -> "Zelle";
            case "VENMO_MANUAL" -> "Venmo";
            case "CASH_APP_MANUAL" -> "Cash App";
            case "CASH" -> "Cash";
            case "CHECK" -> "Check";
            case "OTHER_MANUAL" -> "Other";
            default -> code;
        };
    }

    private static String escape(String value) {
        if (value == null) {
            return "";
        }
        return value
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;");
    }

    private ManualPaymentConfirmationEmailJobResponse fail(String message) {
        return ManualPaymentConfirmationEmailJobResponse.builder()
            .success(false)
            .message(message)
            .processedCount(0L)
            .successCount(0L)
            .failedCount(0L)
            .build();
    }

    @Cacheable(cacheNames = "tenantEmailFromCache", key = "#tenantId", unless = "#result == null || #result.isEmpty()")
    public String resolveFromEmail(String tenantId) {
        if (tenantId == null || tenantId.isBlank()) {
            return "";
        }
        Optional<TenantEmailAddress> preferredContact = tenantEmailAddressRepository.findFirstByTenantIdAndEmailTypeAndIsActiveTrueOrderByIsDefaultDesc(
            tenantId,
            TenantEmailType.CONTACT
        );
        if (preferredContact.isPresent()) {
            return preferredContact.get().getEmailAddress();
        }
        Optional<TenantEmailAddress> defaultEmail = tenantEmailAddressRepository.findFirstByTenantIdAndIsDefaultTrueAndIsActiveTrueOrderByIdAsc(
            tenantId
        );
        if (defaultEmail.isPresent()) {
            return defaultEmail.get().getEmailAddress();
        }
        List<TenantEmailAddress> activeEmails = tenantEmailAddressRepository.findByTenantIdAndIsActiveTrue(tenantId);
        if (!activeEmails.isEmpty()) {
            return activeEmails.get(0).getEmailAddress();
        }
        return "";
    }
}
