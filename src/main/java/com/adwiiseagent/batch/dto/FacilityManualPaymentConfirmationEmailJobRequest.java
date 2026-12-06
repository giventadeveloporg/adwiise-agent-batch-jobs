package com.adwiiseagent.batch.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import lombok.Data;

/**
 * Request for facility manual payment confirmation email (after REQUESTED create).
 */
@Data
public class FacilityManualPaymentConfirmationEmailJobRequest {

    @NotNull
    private Long paymentRequestId;

    private Long facilitySpaceId;

    private Long facilityBookingId;

    @NotBlank
    @Email
    @Size(max = 255)
    private String recipientEmail;

    @Size(max = 255)
    private String recipientName;

    @NotBlank
    @Size(max = 100)
    private String paymentMethod;

    @NotNull
    private BigDecimal amount;

    @Size(max = 10)
    private String currency;

    @Size(max = 255)
    private String paymentHandle;

    @Size(max = 2000)
    private String paymentInstructions;

    @Size(max = 255)
    private String spaceName;

    @Size(max = 500)
    private String spaceAddressText;

    @NotBlank
    @Size(max = 255)
    private String tenantId;

    @Size(max = 100)
    private String transactionReference;

    @Size(max = 64)
    private String bookingStartAt;

    @Size(max = 64)
    private String bookingEndAt;
}
