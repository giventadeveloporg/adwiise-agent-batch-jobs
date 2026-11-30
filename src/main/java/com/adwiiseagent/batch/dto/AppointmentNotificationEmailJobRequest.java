package com.adwiiseagent.batch.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Sent by adwiise-agent-service when a visitor books, cancels or reschedules an appointment with the owner of a
 * personal profile site (the owner's own Calendly). Carries everything the email needs, so no database read is required.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AppointmentNotificationEmailJobRequest {

    @NotBlank
    private String tenantId;

    private Long appointmentId;

    /** BOOKED, CANCELLED or RESCHEDULED. */
    @NotBlank
    private String eventType;

    /** Owner's inbox (public_profile.contact_email). Empty uses the tenant's CONTACT email address. */
    private String toEmail;

    private String ownerName;

    /** IANA zone of the owner's Calendly account, e.g. America/New_York. Times are shown in it. */
    private String ownerTimeZone;

    private String inviteeName;

    private String inviteeEmail;

    private String inviteePhone;

    private String inviteeTimeZone;

    private String eventTypeName;

    /** ISO-8601 with offset. */
    private String startAt;

    private String endAt;

    private String locationValue;

    /** JSON [{"question":"...","answer":"..."}]. */
    private String answersJson;

    private String cancelReason;
}
