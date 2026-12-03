package com.adwiiseagent.batch.dto;

import lombok.Builder;
import lombok.Data;

/**
 * Immediate accept response for event ticket QR bulk email job.
 */
@Data
@Builder
public class EventTicketQrBulkEmailResponse {

    private String jobId;
    private String status;
    private Long eventId;
    private String tenantId;
    private Long estimatedRecords;
    private String message;
    private Boolean success;
    private Long jobExecutionId;
    private Long processedCount;
    private Long successCount;
    private Long failedCount;
    private Long skippedCount;
}
