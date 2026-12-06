package com.adwiiseagent.batch.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

/**
 * Request to email QR ticket confirmations to all COMPLETED (issued) tickets for an event.
 */
@Data
public class EventTicketQrBulkEmailRequest {

    @NotNull(message = "eventId is required")
    private Long eventId;

    @NotBlank(message = "tenantId is required")
    private String tenantId;

    /** Unique job identifier (optional; generated when blank). */
    private String jobId;

    /**
     * App origin used in unsubscribe / QR links (e.g. https://www.example.com).
     * Required so emails match the single-ticket confirmation path.
     */
    @NotBlank(message = "emailHostUrlPrefix is required")
    private String emailHostUrlPrefix;

    /**
     * Optional promotion email template id (EVENT_PROMOTION).
     * When set, ticket emails use the template for header/footer/subject/from branding wrap.
     */
    private Long templateId;
}
