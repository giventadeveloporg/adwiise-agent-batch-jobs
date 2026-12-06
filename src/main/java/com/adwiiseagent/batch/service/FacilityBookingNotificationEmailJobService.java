package com.adwiiseagent.batch.service;

import com.adwiiseagent.batch.domain.BatchJobExecution;
import com.adwiiseagent.batch.domain.TenantEmailAddress;
import com.adwiiseagent.batch.domain.enumeration.TenantEmailType;
import com.adwiiseagent.batch.dto.ContactFormEmailJobResponse;
import com.adwiiseagent.batch.dto.FacilityBookingNotificationEmailJobRequest;
import com.adwiiseagent.batch.repository.TenantEmailAddressRepository;
import java.util.LinkedHashSet;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
@Slf4j
public class FacilityBookingNotificationEmailJobService {

    private final BatchJobExecutionService batchJobExecutionService;
    private final TenantEmailAddressRepository tenantEmailAddressRepository;
    private final EmailService emailService;
    private final EmailContentBuilderService emailContentBuilderService;

    @Value("${aws.ses.from-email:}")
    private String configuredSesFromEmail;

    public ContactFormEmailJobResponse send(FacilityBookingNotificationEmailJobRequest request) {
        BatchJobExecution execution = batchJobExecutionService.createJobExecution(
            "facilityBookingNotificationEmailJob",
            "FACILITY_BOOKING_NOTIFICATION_EMAIL",
            request.getTenantId(),
            "API",
            String.format("{\"bookingId\":%s,\"eventType\":\"%s\"}", request.getBookingId(), request.getEventType())
        );
        Long executionId = execution.getId();
        try {
            Optional<TenantEmailAddress> tenantAddress = tenantContactAddress(request.getTenantId());
            String adminTo = blank(request.getToEmail())
                ? tenantAddress
                    .map(a -> blank(a.getCopyToEmailAddress()) ? a.getEmailAddress() : a.getCopyToEmailAddress())
                    .orElse(null)
                : request.getToEmail().trim();

            LinkedHashSet<String> sources = new LinkedHashSet<>();
            tenantAddress.ifPresent(a -> addIfPresent(sources, a.getEmailAddress()));
            addIfPresent(sources, configuredSesFromEmail);
            if (sources.isEmpty()) {
                return finish(executionId, false, "No verified FROM address for tenant " + request.getTenantId());
            }

            String subject = subject(request);
            String body = bodyHtml(request);
            String lastError = null;

            // Notify admin (CONTACT inbox)
            if (!blank(adminTo)) {
                for (String from : sources) {
                    try {
                        emailService.sendEmail(from, request.getRequesterEmail(), adminTo, subject, body, true);
                        lastError = null;
                        break;
                    } catch (RuntimeException ex) {
                        lastError = ex.getMessage();
                        log.warn("Facility booking admin email from {} rejected: {}", from, ex.getMessage());
                    }
                }
            }

            // Also notify requester on status changes (except pure REQUESTED admin-only)
            String requester = request.getRequesterEmail();
            if (!blank(requester) && !"REQUESTED".equalsIgnoreCase(request.getEventType())) {
                String requesterSubject = "Your facility booking #" + request.getBookingId() + " — " + request.getEventType();
                for (String from : sources) {
                    try {
                        emailService.sendEmail(from, null, requester.trim(), requesterSubject, body, true);
                        return finish(executionId, true, null);
                    } catch (RuntimeException ex) {
                        lastError = ex.getMessage();
                    }
                }
            }

            if (blank(adminTo) && blank(requester)) {
                return finish(executionId, false, "No recipient email for facility booking notification");
            }
            return finish(executionId, lastError == null, lastError);
        } catch (Exception e) {
            log.error("Facility booking email job {} failed: {}", executionId, e.getMessage(), e);
            return finish(executionId, false, e.getMessage());
        }
    }

    private Optional<TenantEmailAddress> tenantContactAddress(String tenantId) {
        Optional<TenantEmailAddress> contact =
            tenantEmailAddressRepository.findFirstByTenantIdAndEmailTypeAndIsActiveTrueOrderByIsDefaultDesc(
                tenantId,
                TenantEmailType.CONTACT
            );
        return contact.isPresent()
            ? contact
            : tenantEmailAddressRepository.findFirstByTenantIdAndIsDefaultTrueAndIsActiveTrueOrderByIdAsc(tenantId);
    }

    private String subject(FacilityBookingNotificationEmailJobRequest request) {
        return "Facility booking #" + request.getBookingId() + " — " + request.getEventType();
    }

    private String bodyHtml(FacilityBookingNotificationEmailJobRequest request) {
        StringBuilder inner = new StringBuilder();
        inner
            .append("<h2>Facility booking update</h2>")
            .append("<p><strong>Event:</strong> ")
            .append(esc(request.getEventType()))
            .append("</p>")
            .append("<p><strong>Status:</strong> ")
            .append(esc(request.getStatus()))
            .append("</p>")
            .append("<p><strong>Requester:</strong> ")
            .append(esc(request.getRequesterName()))
            .append(" &lt;")
            .append(esc(request.getRequesterEmail()))
            .append("&gt;</p>")
            .append("<p><strong>Organization:</strong> ")
            .append(esc(request.getOrganizationName()))
            .append("</p>")
            .append("<p><strong>Space:</strong> ")
            .append(
                request.getSpaceName() != null && !request.getSpaceName().isBlank()
                    ? esc(request.getSpaceName())
                    : ("#" + request.getFacilitySpaceId())
            )
            .append("</p>");
        if (request.getSpaceAddressText() != null && !request.getSpaceAddressText().isBlank()) {
            inner.append("<p><strong>Location:</strong> ").append(esc(request.getSpaceAddressText().trim())).append("</p>");
        }
        inner
            .append("<p><strong>When:</strong> ")
            .append(esc(request.getStartAt()))
            .append(" → ")
            .append(esc(request.getEndAt()))
            .append("</p>")
            .append("<p><strong>Purpose:</strong> ")
            .append(esc(request.getPurpose()))
            .append("</p>");
        if (!blank(request.getManualPaymentMethodType())) {
            inner
                .append("<p><strong>Payment method:</strong> ")
                .append(esc(manualPaymentMethodLabel(request.getManualPaymentMethodType())))
                .append("</p>");
        }
        inner
            .append("<p><strong>Quote / Deposit:</strong> ")
            .append(request.getQuotedAmount())
            .append(" / ")
            .append(request.getDepositAmount())
            .append(" ")
            .append(esc(request.getCurrency()))
            .append("</p>");

        String headerUrl = emailContentBuilderService.resolveFacilityOrTenantEmailHeaderImageUrl(
            request.getFacilitySpaceId(),
            request.getTenantId()
        );
        return emailContentBuilderService.wrapTransactionalEmailHtml(headerUrl, inner.toString(), request.getTenantId());
    }

    private static String manualPaymentMethodLabel(String code) {
        if (blank(code)) return "";
        return switch (code.trim().toUpperCase()) {
            case "ZELLE_MANUAL" -> "Zelle";
            case "VENMO_MANUAL" -> "Venmo";
            case "CASH_APP_MANUAL" -> "Cash App";
            case "CASH" -> "Cash";
            case "CHECK" -> "Check";
            case "OTHER_MANUAL" -> "Other";
            default -> code.trim();
        };
    }

    private ContactFormEmailJobResponse finish(Long executionId, boolean sent, String error) {
        batchJobExecutionService.completeJobExecution(
            executionId,
            sent ? "COMPLETED" : "FAILED",
            1L,
            sent ? 1L : 0L,
            sent ? 0L : 1L,
            error
        );
        return ContactFormEmailJobResponse.builder()
            .success(sent)
            .message(sent ? "Facility booking email sent" : error)
            .jobExecutionId(executionId)
            .processedCount(1L)
            .successCount(sent ? 1L : 0L)
            .failedCount(sent ? 0L : 1L)
            .build();
    }

    private static boolean blank(String s) {
        return s == null || s.trim().isEmpty();
    }

    private static void addIfPresent(LinkedHashSet<String> set, String value) {
        if (!blank(value)) set.add(value.trim());
    }

    private static String esc(String s) {
        if (s == null) return "";
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}
