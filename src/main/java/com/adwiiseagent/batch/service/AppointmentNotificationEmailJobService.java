package com.adwiiseagent.batch.service;

import com.adwiiseagent.batch.domain.BatchJobExecution;
import com.adwiiseagent.batch.domain.TenantEmailAddress;
import com.adwiiseagent.batch.repository.TenantEmailAddressRepository;
import java.util.Optional;
import com.adwiiseagent.batch.domain.enumeration.TenantEmailType;
import com.adwiiseagent.batch.dto.AppointmentNotificationEmailJobRequest;
import com.adwiiseagent.batch.dto.ContactFormEmailJobResponse;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashSet;
import java.util.Locale;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * Emails the owner of a personal profile site when a visitor books, cancels or reschedules through the owner's Calendly.
 * The visitor's own confirmation and reminders stay with Calendly.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class AppointmentNotificationEmailJobService {

    private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("EEEE, MMMM d, yyyy 'at' h:mm a", Locale.US);
    private static final DateTimeFormatter UNTIL = DateTimeFormatter.ofPattern("h:mm a", Locale.US);

    private final BatchJobExecutionService batchJobExecutionService;
    private final TenantEmailAddressRepository tenantEmailAddressRepository;
    private final EmailContentBuilderService emailContentBuilderService;
    private final EmailService emailService;
    private final ObjectMapper objectMapper;

    @Value("${aws.ses.from-email:}")
    private String configuredSesFromEmail;

    public ContactFormEmailJobResponse send(AppointmentNotificationEmailJobRequest request) {
        BatchJobExecution execution = batchJobExecutionService.createJobExecution(
            "appointmentNotificationEmailJob",
            "APPOINTMENT_NOTIFICATION_EMAIL",
            request.getTenantId(),
            "API",
            String.format("{\"appointmentId\":%s,\"eventType\":\"%s\"}", request.getAppointmentId(), request.getEventType())
        );
        Long executionId = execution.getId();
        try {
            Optional<TenantEmailAddress> tenantAddress = tenantContactAddress(request.getTenantId());
            String to = blank(request.getToEmail())
                ? tenantAddress.map(a -> blank(a.getCopyToEmailAddress()) ? a.getEmailAddress() : a.getCopyToEmailAddress()).orElse(null)
                : request.getToEmail().trim();
            if (blank(to)) {
                return finish(executionId, false, "No owner email: set Contact email on the profile or a CONTACT tenant email address");
            }
            // SES sends only from verified identities: the tenant's address first, then the platform default.
            LinkedHashSet<String> sources = new LinkedHashSet<>();
            tenantAddress.ifPresent(a -> addIfPresent(sources, a.getEmailAddress()));
            addIfPresent(sources, configuredSesFromEmail);
            if (sources.isEmpty()) {
                return finish(executionId, false, "No verified FROM address for tenant " + request.getTenantId());
            }

            String subject = subject(request);
            String body = body(request);
            String replyTo = blank(request.getInviteeEmail()) ? null : request.getInviteeEmail().trim();
            String lastError = null;
            for (String from : sources) {
                try {
                    emailService.sendEmail(from, replyTo, to, subject, body, true);
                    return finish(executionId, true, null);
                } catch (RuntimeException ex) {
                    lastError = ex.getMessage();
                    log.warn("Appointment email from {} to {} was rejected: {}", from, to, ex.getMessage());
                }
            }
            return finish(executionId, false, lastError != null ? lastError : "Appointment email was not sent");
        } catch (Exception e) {
            log.error("Appointment email job {} failed: {}", executionId, e.getMessage(), e);
            return finish(executionId, false, e.getMessage());
        }
    }

    /** The tenant's active CONTACT address, else its default active address. */
    private Optional<TenantEmailAddress> tenantContactAddress(String tenantId) {
        Optional<TenantEmailAddress> contact = tenantEmailAddressRepository.findFirstByTenantIdAndEmailTypeAndIsActiveTrueOrderByIsDefaultDesc(
            tenantId,
            TenantEmailType.CONTACT
        );
        return contact.isPresent() ? contact : tenantEmailAddressRepository.findFirstByTenantIdAndIsDefaultTrueAndIsActiveTrueOrderByIdAsc(tenantId);
    }

    private String subject(AppointmentNotificationEmailJobRequest request) {
        String who = blank(request.getInviteeName()) ? request.getInviteeEmail() : request.getInviteeName();
        String when = formatStart(request);
        return switch (upper(request.getEventType())) {
            case "CANCELLED" -> "Cancelled: " + who + " (" + when + ")";
            case "RESCHEDULED" -> "Rescheduled: " + who + " moved their appointment (" + when + ")";
            default -> "New appointment: " + who + " on " + when;
        };
    }

    String body(AppointmentNotificationEmailJobRequest request) {
        String tenantId = request.getTenantId();
        StringBuilder html = new StringBuilder("<!DOCTYPE html><html><head><meta charset='UTF-8'></head><body>");
        String header = emailContentBuilderService.getTenantEmailHeaderImageUrl(tenantId);
        if (!blank(header)) {
            html.append("<div style='text-align:center;margin-bottom:20px;'><img src='")
                .append(escape(header))
                .append("' alt='Header' style='max-width:100%;height:auto;' /></div>");
        }
        String headline = switch (upper(request.getEventType())) {
            case "CANCELLED" -> "An appointment was cancelled";
            case "RESCHEDULED" -> "An appointment was rescheduled";
            default -> "You have a new appointment";
        };
        html.append("<div style='font-family:Arial,sans-serif;font-size:15px;color:#1f2937;'>");
        if (!blank(request.getOwnerName())) {
            html.append("<p>Hi ").append(escape(request.getOwnerName())).append(",</p>");
        }
        html.append("<p><strong>").append(headline).append("</strong></p>");
        html.append("<table cellpadding='6' style='border-collapse:collapse;'>");
        row(html, "With", request.getInviteeName());
        row(html, "Email", request.getInviteeEmail());
        row(html, "Phone", request.getInviteePhone());
        row(html, "Service", request.getEventTypeName());
        row(html, "When", formatStart(request) + formatEnd(request));
        if (!blank(request.getInviteeTimeZone()) && !request.getInviteeTimeZone().equals(request.getOwnerTimeZone())) {
            row(html, "Their time zone", request.getInviteeTimeZone());
        }
        row(html, "Where", request.getLocationValue());
        if (!"BOOKED".equals(upper(request.getEventType()))) {
            row(html, "Reason", request.getCancelReason());
        }
        html.append("</table>");
        appendAnswers(html, request.getAnswersJson());
        if ("RESCHEDULED".equals(upper(request.getEventType()))) {
            html.append("<p>The new time arrives as a separate new appointment email.</p>");
        }
        html.append("<p style='color:#6b7280;font-size:13px;'>Reply to this email to write to them. ")
            .append("All appointments are listed in the admin under Personal Profile Site, Appointments.</p>");
        html.append("</div>");
        String footer = emailContentBuilderService.getTenantEmailFooterHtml(tenantId);
        if (!blank(footer)) {
            html.append("<div>").append(footer).append("</div>");
        }
        return html.append("</body></html>").toString();
    }

    private void appendAnswers(StringBuilder html, String answersJson) {
        if (blank(answersJson)) {
            return;
        }
        try {
            JsonNode answers = objectMapper.readTree(answersJson);
            if (!answers.isArray() || answers.isEmpty()) {
                return;
            }
            html.append("<p><strong>Their answers</strong></p><ul>");
            for (JsonNode qa : answers) {
                html.append("<li><em>")
                    .append(escape(qa.path("question").asText("")))
                    .append("</em><br/>")
                    .append(escape(qa.path("answer").asText("")).replace("\n", "<br/>"))
                    .append("</li>");
            }
            html.append("</ul>");
        } catch (Exception ex) {
            log.debug("Appointment answers were not JSON: {}", ex.getMessage());
        }
    }

    private String formatStart(AppointmentNotificationEmailJobRequest request) {
        OffsetDateTime start = parse(request.getStartAt());
        if (start == null) {
            return "time not given";
        }
        ZoneId zone = zone(request.getOwnerTimeZone());
        String text = start.atZoneSameInstant(zone).format(WHEN);
        return text + " (" + zone.getId() + ")";
    }

    private String formatEnd(AppointmentNotificationEmailJobRequest request) {
        OffsetDateTime end = parse(request.getEndAt());
        if (end == null) {
            return "";
        }
        return ", until " + end.atZoneSameInstant(zone(request.getOwnerTimeZone())).format(UNTIL);
    }

    private static ZoneId zone(String id) {
        try {
            return blank(id) ? ZoneId.of("UTC") : ZoneId.of(id);
        } catch (Exception ex) {
            return ZoneId.of("UTC");
        }
    }

    private static OffsetDateTime parse(String iso) {
        try {
            return blank(iso) ? null : OffsetDateTime.parse(iso);
        } catch (Exception ex) {
            return null;
        }
    }

    private static void row(StringBuilder html, String label, String value) {
        if (blank(value)) {
            return;
        }
        html.append("<tr><td style='color:#6b7280;vertical-align:top;'>")
            .append(label)
            .append("</td><td>")
            .append(escape(value))
            .append("</td></tr>");
    }

    private ContactFormEmailJobResponse finish(Long executionId, boolean sent, String error) {
        batchJobExecutionService.completeJobExecution(executionId, sent ? "COMPLETED" : "FAILED", 1L, sent ? 1L : 0L, sent ? 0L : 1L, error);
        return ContactFormEmailJobResponse.builder()
            .success(sent)
            .message(sent ? "Appointment email sent" : error)
            .jobExecutionId(executionId)
            .processedCount(1L)
            .successCount(sent ? 1L : 0L)
            .failedCount(sent ? 0L : 1L)
            .build();
    }

    private static void addIfPresent(LinkedHashSet<String> set, String value) {
        if (!blank(value) && !"noreply@example.com".equalsIgnoreCase(value.trim())) {
            set.add(value.trim());
        }
    }

    private static String upper(String value) {
        return value == null ? "" : value.trim().toUpperCase(Locale.ROOT);
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }

    private static String escape(String input) {
        if (input == null) {
            return "";
        }
        return input.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;").replace("'", "&#39;");
    }
}
