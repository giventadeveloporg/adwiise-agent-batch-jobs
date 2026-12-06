package com.adwiiseagent.batch.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class FacilityBookingNotificationEmailJobRequest {

    @NotBlank
    private String tenantId;

    private Long bookingId;

    /** REQUESTED, APPROVED, DENIED, DEPOSIT_PENDING, CONFIRMED, REMINDER */
    @NotBlank
    private String eventType;

    private String requesterName;
    private String requesterEmail;
    private String requesterPhone;
    private String organizationName;
    private String purpose;
    private Long facilitySpaceId;
    private String spaceName;
    private String spaceAddressText;
    private String status;
    private Object quotedAmount;
    private Object depositAmount;
    private String currency;
    private String startAt;
    private String endAt;
    private String toEmail;

    /** Optional offline method chosen at booking create (ZELLE_MANUAL, VENMO_MANUAL, …). */
    private String manualPaymentMethodType;
}
