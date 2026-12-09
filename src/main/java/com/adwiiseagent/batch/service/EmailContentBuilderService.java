package com.adwiiseagent.batch.service;

import com.adwiiseagent.batch.domain.PromotionEmailTemplate;
import com.adwiiseagent.batch.domain.TenantSettings;
import com.adwiiseagent.batch.dto.ContactFormEmailJobRequest;
import com.adwiiseagent.batch.dto.EventCompetitionSummaryRow;
import com.adwiiseagent.batch.dto.EventCompetitionWinnerHighlight;
import com.adwiiseagent.batch.dto.ManualPaymentConfirmationEmailJobRequest;
import com.adwiiseagent.batch.dto.ManualPaymentTicketEmailJobRequest;
import com.adwiiseagent.batch.repository.TenantSettingsRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Service for building email content from templates.
 * Handles header/footer images and tenant-specific footer HTML.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class EmailContentBuilderService {

    private final S3Service s3Service;
    private final TenantSettingsRepository tenantSettingsRepository;
    private final CacheManager cacheManager;
    private final JdbcTemplate jdbcTemplate;

    /**
     * Build email content from template.
     *
     * @param template the email template
     * @return map with "subject" and "bodyHtml" keys
     */
    public Map<String, String> buildEmailContent(PromotionEmailTemplate template) {
        return buildEmailContent(template, null, null, null);
    }

    /**
     * Build email content from template with optional overrides.
     *
     * @param template the email template
     * @param subjectOverride optional subject override
     * @param bodyHtmlOverride optional body HTML override
     * @return map with "subject" and "bodyHtml" keys
     */
    public Map<String, String> buildEmailContent(
        PromotionEmailTemplate template,
        String subjectOverride,
        String bodyHtmlOverride
    ) {
        return buildEmailContent(template, subjectOverride, bodyHtmlOverride, null);
    }

    /**
     * Build email content from template with fallback to tenant settings.
     *
     * @param template the email template
     * @param subjectOverride optional subject override
     * @param bodyHtmlOverride optional body HTML override
     * @param tenantIdForFallback the tenant ID to use for fallback to tenant settings
     * @return Map containing "subject" and "bodyHtml" keys
     */
    public Map<String, String> buildEmailContent(
        PromotionEmailTemplate template,
        String subjectOverride,
        String bodyHtmlOverride,
        String tenantIdForFallback
    ) {
        log.debug("Building email content for template: id={}, name={}, tenantIdForFallback={}",
            template.getId(), template.getTemplateName(), tenantIdForFallback);

        String subject = subjectOverride != null && !subjectOverride.isEmpty()
            ? subjectOverride
            : template.getSubject();
        String bodyHtml = bodyHtmlOverride != null && !bodyHtmlOverride.isEmpty()
            ? bodyHtmlOverride
            : template.getBodyHtml();

        // Build full HTML with header and footer images if available
        StringBuilder fullHtml = new StringBuilder();
        fullHtml.append("<!DOCTYPE html><html><head><meta charset='UTF-8'></head><body>");

        // Add header image - check template first, then fall back to tenant settings
        String headerImageUrl = template.getHeaderImageUrl();
        log.debug("Template header image URL: {}", headerImageUrl);
        if (headerImageUrl == null || headerImageUrl.isEmpty()) {
            // Fall back to tenant settings header image
            log.debug("Template has no header image, checking tenant settings for tenant: {}", tenantIdForFallback);
            headerImageUrl = getTenantEmailHeaderImageUrl(tenantIdForFallback);
            log.debug("Tenant settings header image URL: {}", headerImageUrl);
        }
        if (headerImageUrl != null && !headerImageUrl.isEmpty()) {
            log.debug("Adding header image to email: {}", headerImageUrl);
            fullHtml.append("<div style='text-align: center; margin-bottom: 20px;'>");
            fullHtml.append("<img src='")
                .append(headerImageUrl)
                .append("' alt='Header' style='max-width: 100%; height: auto;' />");
            fullHtml.append("</div>");
        } else {
            log.debug("No header image URL found for template or tenant");
        }

        // Add body HTML
        fullHtml.append("<div>").append(bodyHtml).append("</div>");

        // Add footer HTML if available (from template)
        if (template.getFooterHtml() != null && !template.getFooterHtml().isEmpty()) {
            fullHtml.append("<div>").append(template.getFooterHtml()).append("</div>");
        }

        // Add footer image if available (for backward compatibility)
        if (template.getFooterImageUrl() != null && !template.getFooterImageUrl().isEmpty()) {
            fullHtml.append("<div style='text-align: center; margin-top: 20px;'>");
            fullHtml.append("<img src='")
                .append(template.getFooterImageUrl())
                .append("' alt='Footer' style='max-width: 100%; height: auto;' />");
            fullHtml.append("</div>");
        }

        // Add tenant email footer HTML from tenant settings (FALLBACK)
        // Only add if template doesn't have footer HTML or footer image
        boolean templateHasFooter = (template.getFooterHtml() != null && !template.getFooterHtml().isEmpty()) ||
                                     (template.getFooterImageUrl() != null && !template.getFooterImageUrl().isEmpty());

        if (!templateHasFooter) {
            String tenantFooterHtml = getTenantEmailFooterHtml(tenantIdForFallback);
            appendFullWidthTenantFooter(fullHtml, tenantFooterHtml);
        }

        fullHtml.append("</body></html>");

        Map<String, String> result = new HashMap<>();
        result.put("subject", subject);
        result.put("bodyHtml", fullHtml.toString());

        return result;
    }

    /**
     * Get tenant email header image URL from tenant settings.
     *
     * @param tenantId the tenant ID
     * @return the header image URL, or empty string if not available
     */
    public String getTenantEmailHeaderImageUrl(String tenantId) {
        if (tenantId == null || tenantId.isEmpty()) {
            log.debug("Tenant ID is null or empty, skipping header image");
            return "";
        }

        try {
            return tenantSettingsRepository
                .findByTenantId(tenantId)
                .map(tenantSettings -> {
                    String emailHeaderImageUrl = tenantSettings.getEmailHeaderImageUrl();
                    log.debug("Found tenant settings for tenant {}: emailHeaderImageUrl={}",
                        tenantId, emailHeaderImageUrl);
                    return emailHeaderImageUrl != null && !emailHeaderImageUrl.isEmpty()
                        ? emailHeaderImageUrl
                        : "";
                })
                .orElseGet(() -> {
                    log.debug("Tenant settings not found for tenant: {}", tenantId);
                    return "";
                });
        } catch (Exception e) {
            log.error("Error getting tenant email header image URL for tenant {}: {}",
                tenantId, e.getMessage(), e);
            return "";
        }
    }

    /**
     * Get tenant logo image URL from tenant settings (for {{LOGO_URL}} replacement).
     */
    public String getTenantLogoImageUrl(String tenantId) {
        if (tenantId == null || tenantId.isEmpty()) {
            return "";
        }
        try {
            return tenantSettingsRepository
                .findByTenantId(tenantId)
                .map(tenantSettings -> {
                    String logoImageUrl = tenantSettings.getLogoImageUrl();
                    return logoImageUrl != null && !logoImageUrl.isEmpty() ? logoImageUrl : "";
                })
                .orElse("");
        } catch (Exception e) {
            log.error("Error getting tenant logo image URL for tenant {}: {}",
                tenantId, e.getMessage(), e);
            return "";
        }
    }

    /**
     * Get event email header image URL from event_details.
     *
     * @param eventId the event ID
     * @return the header image URL, or empty string if not available
     */
    public String getEventEmailHeaderImageUrl(Long eventId) {
        return getEventEmailHeaderImageUrl(eventId, null);
    }

    /**
     * Same as {@link #getEventEmailHeaderImageUrl(Long)}, but only when the event belongs to
     * {@code tenantId} (when given), so one tenant's email never shows another tenant's image.
     */
    public String getEventEmailHeaderImageUrl(Long eventId, String tenantId) {
        if (eventId == null) {
            return "";
        }
        try {
            boolean byTenant = tenantId != null && !tenantId.isBlank();
            List<Map<String, Object>> rows = byTenant
                ? jdbcTemplate.queryForList(
                    "SELECT email_header_image_url FROM event_details WHERE id = ? AND tenant_id = ?",
                    eventId,
                    tenantId
                )
                : jdbcTemplate.queryForList(
                    "SELECT email_header_image_url FROM event_details WHERE id = ?",
                    eventId
                );
            if (rows.isEmpty()) {
                log.debug("Event {} not found when resolving email header image", eventId);
                return "";
            }
            Object value = rows.get(0).get("email_header_image_url");
            if (value == null) {
                return "";
            }
            String headerImageUrl = String.valueOf(value).trim();
            return headerImageUrl.isEmpty() ? "" : headerImageUrl;
        } catch (Exception e) {
            log.error("Error getting event email header image URL for event {}: {}",
                eventId, e.getMessage(), e);
            return "";
        }
    }

    /**
     * Event media flagged as email header image (flyer/header upload on the event).
     */
    public String getEventMediaEmailHeaderImageUrl(Long eventId) {
        return getEventMediaEmailHeaderImageUrl(eventId, null);
    }

    /** Event media flagged as email header image, limited to {@code tenantId} when given. */
    public String getEventMediaEmailHeaderImageUrl(Long eventId, String tenantId) {
        return getEventMediaFileUrlByFlag(eventId, tenantId, "is_email_header_image");
    }

    /** Event media flagged as event flyer. */
    public String getEventFlyerImageUrl(Long eventId) {
        return getEventFlyerImageUrl(eventId, null);
    }

    /** Event media flagged as event flyer, limited to {@code tenantId} when given. */
    public String getEventFlyerImageUrl(Long eventId, String tenantId) {
        return getEventMediaFileUrlByFlag(eventId, tenantId, "event_flyer");
    }

    /** Event media flagged as home page hero image, limited to {@code tenantId} when given. */
    public String getEventHomePageHeroImageUrl(Long eventId, String tenantId) {
        return getEventMediaFileUrlByFlag(eventId, tenantId, "is_home_page_hero_image");
    }

    private String getEventMediaFileUrlByFlag(Long eventId, String tenantId, String booleanColumn) {
        if (eventId == null || booleanColumn == null || booleanColumn.isBlank()) {
            return "";
        }
        // Whitelist column names to avoid SQL injection via identifiers
        if (!"is_email_header_image".equals(booleanColumn)
            && !"event_flyer".equals(booleanColumn)
            && !"is_hero_image".equals(booleanColumn)
            && !"is_home_page_hero_image".equals(booleanColumn)) {
            return "";
        }
        try {
            boolean byTenant = tenantId != null && !tenantId.isBlank();
            String sql = "SELECT file_url FROM event_media WHERE event_id = ?"
                + (byTenant ? " AND tenant_id = ?" : "")
                + " AND COALESCE("
                + booleanColumn
                + ", false) = true AND file_url IS NOT NULL AND btrim(file_url) <> '' ORDER BY id ASC LIMIT 1";
            List<Map<String, Object>> rows = byTenant
                ? jdbcTemplate.queryForList(sql, eventId, tenantId)
                : jdbcTemplate.queryForList(sql, eventId);
            if (rows.isEmpty()) {
                return "";
            }
            Object value = rows.get(0).get("file_url");
            if (value == null) {
                return "";
            }
            String url = String.valueOf(value).trim();
            return url.isEmpty() ? "" : url;
        } catch (Exception e) {
            log.error("Error getting event media ({}) for event {}: {}", booleanColumn, eventId, e.getMessage(), e);
            return "";
        }
    }

    /**
     * Resolve header image for event-scoped emails using only real stored URLs
     * (no invented convention S3 paths that 404).
     * Order: event_details → is_email_header_image → event_flyer → is_home_page_hero_image
     * → tenant settings.
     * Every lookup is limited to {@code tenantId}, so a media row wrongly linked to another
     * tenant's event can never become this tenant's email header.
     */
    public String resolveEventOrTenantEmailHeaderImageUrl(Long eventId, String tenantId) {
        String eventHeader = getEventEmailHeaderImageUrl(eventId, tenantId);
        if (eventHeader != null && !eventHeader.isEmpty()) {
            return eventHeader;
        }
        String mediaHeader = getEventMediaEmailHeaderImageUrl(eventId, tenantId);
        if (mediaHeader != null && !mediaHeader.isEmpty()) {
            return mediaHeader;
        }
        String flyer = getEventFlyerImageUrl(eventId, tenantId);
        if (flyer != null && !flyer.isEmpty()) {
            return flyer;
        }
        String homePageHero = getEventHomePageHeroImageUrl(eventId, tenantId);
        if (homePageHero != null && !homePageHero.isEmpty()) {
            return homePageHero;
        }
        return getTenantEmailHeaderImageUrl(tenantId);
    }

    /**
     * Facility space header → tenant facility-rentals hero → tenant email header.
     */
    public String resolveFacilityOrTenantEmailHeaderImageUrl(Long facilitySpaceId, String tenantId) {
        if (facilitySpaceId != null) {
            try {
                List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                    "SELECT email_header_image_url FROM facility_space WHERE id = ?",
                    facilitySpaceId
                );
                if (!rows.isEmpty()) {
                    Object value = rows.get(0).get("email_header_image_url");
                    if (value != null) {
                        String url = String.valueOf(value).trim();
                        if (!url.isEmpty()) {
                            return url;
                        }
                    }
                }
            } catch (Exception e) {
                log.error("Error getting facility space email header for space {}: {}",
                    facilitySpaceId, e.getMessage(), e);
            }
        }
        String facilityHero = getTenantFacilityRentalsHeroImageUrl(tenantId);
        if (facilityHero != null && !facilityHero.isEmpty()) {
            return facilityHero;
        }
        return getTenantEmailHeaderImageUrl(tenantId);
    }

    /** Shared campus/facility rentals hero from tenant_settings (nullable-safe). */
    public String getTenantFacilityRentalsHeroImageUrl(String tenantId) {
        if (tenantId == null || tenantId.isBlank()) {
            return null;
        }
        try {
            List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT facility_rentals_hero_image_url FROM tenant_settings WHERE tenant_id = ?",
                tenantId
            );
            if (!rows.isEmpty()) {
                Object value = rows.get(0).get("facility_rentals_hero_image_url");
                if (value != null) {
                    String url = String.valueOf(value).trim();
                    if (!url.isEmpty()) {
                        return url;
                    }
                }
            }
        } catch (Exception e) {
            log.error("Error getting facility rentals hero for tenant {}: {}", tenantId, e.getMessage(), e);
        }
        return null;
    }

    /** Full-bleed header image for transactional emails (edge-to-edge width). */
    public void appendFullBleedHeaderImage(StringBuilder fullHtml, String headerImageUrl) {
        if (headerImageUrl == null || headerImageUrl.isEmpty()) {
            return;
        }
        fullHtml.append("<table role=\"presentation\" cellpadding=\"0\" cellspacing=\"0\" border=\"0\" width=\"100%\" style=\"width:100%;border-collapse:collapse;margin:0 0 20px 0;\">")
            .append("<tr><td style=\"padding:0;margin:0;width:100%;\">")
            .append("<img src=\"")
            .append(escapeHtml(headerImageUrl))
            .append("\" alt=\"Header\" style=\"display:block;width:100%;max-width:100%;height:auto;border:0;\" />")
            .append("</td></tr></table>");
    }

    /** Full-width wrapper so tenant footer HTML spans the email viewport. */
    public void appendFullWidthTenantFooter(StringBuilder fullHtml, String footerHtml) {
        if (footerHtml == null || footerHtml.isEmpty()) {
            return;
        }
        fullHtml.append("<table role=\"presentation\" cellpadding=\"0\" cellspacing=\"0\" border=\"0\" width=\"100%\" style=\"width:100%;border-collapse:collapse;\">")
            .append("<tr><td style=\"padding:0;margin:0;width:100%;\">")
            .append(footerHtml)
            .append("</td></tr></table>");
    }

    /**
     * Wrap an inner HTML body fragment with optional full-bleed header and tenant footer.
     */
    public String wrapTransactionalEmailHtml(String headerImageUrl, String bodyInnerHtml, String tenantId) {
        StringBuilder fullHtml = new StringBuilder();
        fullHtml.append("<!DOCTYPE html><html><head><meta charset='UTF-8'></head><body>");
        appendFullBleedHeaderImage(fullHtml, headerImageUrl);
        fullHtml.append("<div style='max-width: 600px; margin: 0 auto; padding: 20px; font-family: Arial, sans-serif; line-height: 1.6; color: #333;'>");
        fullHtml.append(bodyInnerHtml != null ? bodyInnerHtml : "");
        fullHtml.append("</div>");
        appendFullWidthTenantFooter(fullHtml, getTenantEmailFooterHtml(tenantId));
        fullHtml.append("</body></html>");
        return fullHtml.toString();
    }

    /**
     * Get tenant email footer HTML from tenant settings.
     * Downloads footer HTML from S3 and replaces {{LOGO_URL}} placeholder with tenant logo URL.
     * Uses caching to avoid repeated S3 downloads.
     *
     * @param tenantId the tenant ID
     * @return the footer HTML with logo URL replaced, or empty string if not available
     */
    public String getTenantEmailFooterHtml(String tenantId) {
        if (tenantId == null || tenantId.isEmpty()) {
            log.debug("Tenant ID is null or empty, skipping tenant footer HTML");
            return "";
        }

        try {
            return tenantSettingsRepository
                .findByTenantId(tenantId)
                .map(tenantSettings -> {
                    String emailFooterHtmlUrl = tenantSettings.getEmailFooterHtmlUrl();
                    String logoImageUrl = tenantSettings.getLogoImageUrl();

                    // If no footer HTML URL is configured, return empty string
                    if (emailFooterHtmlUrl == null || emailFooterHtmlUrl.isEmpty()) {
                        log.debug("Email footer HTML URL not configured for tenant: {}", tenantId);
                        return "";
                    }

                    // Create cache key including tenantId and logoImageUrl to ensure correct caching
                    // when logo changes, we get fresh footer HTML
                    String cacheKey = "footer:" + tenantId + "|" + (logoImageUrl != null ? logoImageUrl : "");

                    Cache cache = cacheManager.getCache("tenantFooterHtmlCache");
                    String cachedFooterHtml = null;
                    if (cache != null) {
                        cachedFooterHtml = cache.get(cacheKey, String.class);
                    }
                    if (cachedFooterHtml != null) {
                        log.debug("Cache hit for footer HTML for tenant: {}", tenantId);
                        return cachedFooterHtml;
                    }

                    log.debug("Cache miss for footer HTML for tenant: {}, fetching from S3", tenantId);

                    // Download footer HTML from S3 with retry logic
                    // Retry up to 3 times with exponential backoff (1s, 2s, 4s)
                    String footerHtml = s3Service.downloadHtmlFromUrlWithRetry(emailFooterHtmlUrl, 3, 1000);
                    if (footerHtml == null || footerHtml.isEmpty()) {
                        log.warn("Downloaded footer HTML is empty for tenant: {} after retries", tenantId);
                        return "";
                    }
                    log.debug("Downloaded footer HTML from S3 for tenant: {}", tenantId);

                    // Replace {{LOGO_URL}} placeholder with tenant logo URL if available
                    if (logoImageUrl != null && !logoImageUrl.isEmpty()) {
                        footerHtml = footerHtml.replace("{{LOGO_URL}}", logoImageUrl);
                        log.debug("Replaced {{LOGO_URL}} placeholder with logo URL for tenant: {}", tenantId);
                    } else {
                        log.debug("Logo image URL not configured for tenant: {}, leaving {{LOGO_URL}} placeholder as is", tenantId);
                    }

                    // Cache the processed footer HTML
                    if (cache != null) {
                        cache.put(cacheKey, footerHtml);
                        log.debug("Cached footer HTML for tenant: {}", tenantId);
                    }

                    return footerHtml;
                })
                .orElseGet(() -> {
                    log.debug("Tenant settings not found for tenant: {}", tenantId);
                    return "";
                });
        } catch (Exception e) {
            log.error("Error getting tenant email footer HTML for tenant {}: {}", tenantId, e.getMessage(), e);
            return "";
        }
    }

    /** Contact emails: centered logo/header, capped at 200px (not full-bleed). */
    private static final int CONTACT_EMAIL_HEADER_MAX_PX = 200;

    /**
     * Contact-form emails only: prefer emailHeaderImageUrl, else logoImageUrl.
     * Does not affect other transactional builders.
     */
    private String resolveContactEmailHeaderImageUrl(String tenantId) {
        String headerImageUrl = getTenantEmailHeaderImageUrl(tenantId);
        if (headerImageUrl != null && !headerImageUrl.isEmpty()) {
            return headerImageUrl;
        }
        if (tenantId == null || tenantId.isEmpty()) {
            return "";
        }
        try {
            return tenantSettingsRepository
                .findByTenantId(tenantId)
                .map(tenantSettings -> {
                    String logoImageUrl = tenantSettings.getLogoImageUrl();
                    return logoImageUrl != null && !logoImageUrl.isEmpty() ? logoImageUrl : "";
                })
                .orElse("");
        } catch (Exception e) {
            log.error("Error resolving contact email header/logo for tenant {}: {}", tenantId, e.getMessage(), e);
            return "";
        }
    }

    /**
     * Contact-form only: centered logo/header at a standard email size (max 200px).
     * Do not use appendFullBleedHeaderImage here — logos were filling half the message.
     */
    private void appendContactEmailHeaderImage(StringBuilder fullHtml, String headerImageUrl) {
        if (headerImageUrl == null || headerImageUrl.isEmpty()) {
            return;
        }
        String size = String.valueOf(CONTACT_EMAIL_HEADER_MAX_PX);
        fullHtml.append("<div style=\"text-align:center;margin:0 0 20px 0;padding:16px 0 0 0;\">")
            .append("<img src=\"")
            .append(escapeHtml(headerImageUrl))
            .append("\" alt=\"Logo\" width=\"")
            .append(size)
            .append("\" style=\"display:inline-block;max-width:")
            .append(size)
            .append("px;max-height:")
            .append(size)
            .append("px;width:auto;height:auto;border:0;\" />")
            .append("</div>");
    }

    /**
     * Build HTML body for the main contact form email using tenant branding.
     */
    public String buildContactEmailBody(ContactFormEmailJobRequest request) {
        String tenantId = request.getTenantId();

        StringBuilder fullHtml = new StringBuilder();
        fullHtml.append("<!DOCTYPE html><html><head><meta charset='UTF-8'></head><body>");

        appendContactEmailHeaderImage(fullHtml, resolveContactEmailHeaderImageUrl(tenantId));

        // Body content
        fullHtml.append("<div style='max-width: 600px; margin: 0 auto; padding: 20px; font-family: Arial, sans-serif; line-height: 1.6; color: #333;'>");
        fullHtml.append("<p><strong>New contact form submission</strong></p>");
        fullHtml.append("<p><strong>Name:</strong> ")
            .append(escapeHtml(request.getFirstName()))
            .append(" ")
            .append(escapeHtml(request.getLastName()))
            .append("</p>");
        fullHtml.append("<p><strong>Email:</strong> ")
            .append(escapeHtml(request.getSenderEmail()))
            .append("</p>");
        fullHtml.append("<p><strong>Message:</strong><br/>")
            .append(escapeHtml(request.getMessageBody()).replace("\n", "<br/>"))
            .append("</p>");
        fullHtml.append("</div>");

        // Footer HTML from tenant_settings.emailFooterHtmlUrl (+ {{LOGO_URL}})
        appendFullWidthTenantFooter(fullHtml, getTenantEmailFooterHtml(tenantId));

        fullHtml.append("</body></html>");
        return fullHtml.toString();
    }

    /**
     * Build HTML body for the visitor confirmation email using tenant branding.
     */
    public String buildContactConfirmationEmailBody(ContactFormEmailJobRequest request) {
        String tenantId = request.getTenantId();

        StringBuilder fullHtml = new StringBuilder();
        fullHtml.append("<!DOCTYPE html><html><head><meta charset='UTF-8'></head><body>");

        appendContactEmailHeaderImage(fullHtml, resolveContactEmailHeaderImageUrl(tenantId));

        // Body content
        fullHtml.append("<div style='max-width: 600px; margin: 0 auto; padding: 20px; font-family: Arial, sans-serif; line-height: 1.6; color: #333;'>");
        fullHtml.append("<p>Dear ")
            .append(escapeHtml(request.getFirstName()))
            .append(" ")
            .append(escapeHtml(request.getLastName()))
            .append(",</p>");
        fullHtml.append("<p>We have received your message and will get back to you as soon as possible.</p>");
        fullHtml.append("<p><strong>Your message details:</strong></p>");
        fullHtml.append("<p><strong>Email:</strong> ")
            .append(escapeHtml(request.getSenderEmail()))
            .append("</p>");
        fullHtml.append("<p><strong>Message:</strong><br/>")
            .append(escapeHtml(request.getMessageBody()).replace("\n", "<br/>"))
            .append("</p>");
        fullHtml.append("</div>");

        // Footer HTML from tenant_settings.emailFooterHtmlUrl (+ {{LOGO_URL}})
        appendFullWidthTenantFooter(fullHtml, getTenantEmailFooterHtml(tenantId));

        fullHtml.append("</body></html>");
        return fullHtml.toString();
    }

    /**
     * Basic HTML escaping for user-provided content.
     */
    private String escapeHtml(String input) {
        if (input == null) {
            return "";
        }
        return input
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&#39;");
    }

    /**
     * Pre-fetch and validate tenant email header and footer before batch processing.
     * Attempts to download header image URL and footer HTML with retries to ensure they are ready.
     *
     * @param tenantId the tenant ID
     * @param maxWaitTimeSeconds maximum time to wait for downloads to complete (in seconds)
     * @return true if header and/or footer are ready, false if both are unavailable after retries
     */
    public boolean ensureHeaderAndFooterReady(String tenantId, int maxWaitTimeSeconds) {
        if (tenantId == null || tenantId.isEmpty()) {
            log.warn("Tenant ID is null or empty, cannot ensure header/footer are ready");
            return false;
        }

        log.info("Ensuring header and footer are ready for tenant: {} (max wait: {}s)", tenantId, maxWaitTimeSeconds);

        AtomicBoolean headerReady = new AtomicBoolean(false);
        AtomicBoolean footerReady = new AtomicBoolean(false);

        try {
            return tenantSettingsRepository
                .findByTenantId(tenantId)
                .map(tenantSettings -> {
                    String emailHeaderImageUrl = tenantSettings.getEmailHeaderImageUrl();
                    String emailFooterHtmlUrl = tenantSettings.getEmailFooterHtmlUrl();
                    String logoImageUrl = tenantSettings.getLogoImageUrl();

                    // Check header image URL (just validate it exists, no download needed for images)
                    if (emailHeaderImageUrl != null && !emailHeaderImageUrl.isEmpty()) {
                        headerReady.set(true);
                        log.info("Header image URL configured for tenant: {}", tenantId);
                    } else {
                        log.debug("No header image URL configured for tenant: {}", tenantId);
                    }

                    // Pre-fetch footer HTML with retries
                    if (emailFooterHtmlUrl != null && !emailFooterHtmlUrl.isEmpty()) {
                        log.info("Pre-fetching footer HTML for tenant: {} from URL: {}", tenantId, emailFooterHtmlUrl);

                        // Use retry logic: 5 retries with 2 second initial delay (total ~62 seconds max)
                        // But cap at maxWaitTimeSeconds
                        int maxRetries = Math.min(5, (int)(maxWaitTimeSeconds / 2));
                        long initialDelay = 2000; // 2 seconds

                        String footerHtml = s3Service.downloadHtmlFromUrlWithRetry(
                            emailFooterHtmlUrl,
                            maxRetries,
                            initialDelay
                        );

                        if (footerHtml != null && !footerHtml.isEmpty()) {
                            // Replace {{LOGO_URL}} placeholder if logo is available
                            if (logoImageUrl != null && !logoImageUrl.isEmpty()) {
                                footerHtml = footerHtml.replace("{{LOGO_URL}}", logoImageUrl);
                            }

                            // Cache the processed footer HTML
                            String cacheKey = "footer:" + tenantId + "|" + (logoImageUrl != null ? logoImageUrl : "");
                            Cache cache = cacheManager.getCache("tenantFooterHtmlCache");
                            if (cache != null) {
                                cache.put(cacheKey, footerHtml);
                            }
                            footerReady.set(true);
                            log.info("Successfully pre-fetched and cached footer HTML for tenant: {}", tenantId);
                        } else {
                            log.warn("Failed to pre-fetch footer HTML for tenant: {} after retries", tenantId);
                        }
                    } else {
                        log.debug("No footer HTML URL configured for tenant: {}", tenantId);
                    }

                    // Return true if at least one (header or footer) is ready, or if neither is configured
                    boolean result = headerReady.get() || footerReady.get() ||
                                   (emailHeaderImageUrl == null || emailHeaderImageUrl.isEmpty()) &&
                                   (emailFooterHtmlUrl == null || emailFooterHtmlUrl.isEmpty());

                    if (result) {
                        log.info("Header/footer readiness check completed for tenant: {} - Header: {}, Footer: {}",
                            tenantId, headerReady.get(), footerReady.get());
                    } else {
                        log.warn("Header and footer are not ready for tenant: {} after retries, but proceeding anyway", tenantId);
                    }

                    return result;
                })
                .orElseGet(() -> {
                    log.warn("Tenant settings not found for tenant: {}, cannot ensure header/footer are ready", tenantId);
                    return false;
                });
        } catch (Exception e) {
            log.error("Error ensuring header and footer are ready for tenant {}: {}", tenantId, e.getMessage(), e);
            // Return false but don't block processing - let it proceed and handle errors gracefully
            return false;
        }
    }

    /**
     * Build HTML body for manual payment confirmation email.
     * Includes payment request details, ticket summary, and payment instructions.
     */
    public String buildManualPaymentConfirmationEmailBody(ManualPaymentConfirmationEmailJobRequest request) {
        String tenantId = request.getTenantId();

        StringBuilder fullHtml = new StringBuilder();
        fullHtml.append("<!DOCTYPE html><html><head><meta charset='UTF-8'></head><body>");

        // Header image: event → media flyer flag → convention S3 → tenant (full-bleed)
        appendFullBleedHeaderImage(
            fullHtml,
            resolveEventOrTenantEmailHeaderImageUrl(request.getEventId(), tenantId)
        );

        // Body content
        fullHtml.append("<div style='max-width: 600px; margin: 0 auto; padding: 20px; font-family: Arial, sans-serif; line-height: 1.6; color: #333;'>");

        fullHtml.append("<h1 style='color: #8b7d6b;'>Payment Request Received</h1>");

        fullHtml.append("<p>Dear ").append(escapeHtml(request.getRecipientName())).append(",</p>");

        fullHtml.append("<p>Thank you for your interest in <strong>")
            .append(escapeHtml(request.getEventTitle()))
            .append("</strong>");
        if (request.getEventDate() != null && !request.getEventDate().isEmpty()) {
            fullHtml.append(" on ").append(escapeHtml(request.getEventDate()));
        }
        if (request.getEventTime() != null && !request.getEventTime().isEmpty()) {
            fullHtml.append(" at ").append(escapeHtml(request.getEventTime()));
        }
        fullHtml.append(". We have received your payment request and it is currently pending confirmation.</p>");

        // Payment Request Details
        fullHtml.append("<h2 style='color: #1f4c8f;'>Payment Request Details</h2>");
        fullHtml.append("<table style='width: 100%; border-collapse: collapse; margin: 20px 0;'>");
        if (request.getTransactionReference() != null && !request.getTransactionReference().isEmpty()) {
            fullHtml.append("<tr><td style='padding: 8px; border-bottom: 1px solid #ddd;'><strong>Transaction Reference:</strong></td>")
                .append("<td style='padding: 8px; border-bottom: 1px solid #ddd;'>")
                .append(escapeHtml(request.getTransactionReference()))
                .append("</td></tr>");
        }
        fullHtml.append("<tr><td style='padding: 8px; border-bottom: 1px solid #ddd;'><strong>Payment Method:</strong></td>")
            .append("<td style='padding: 8px; border-bottom: 1px solid #ddd;'>")
            .append(escapeHtml(request.getPaymentMethod()))
            .append("</td></tr>");
        fullHtml.append("<tr><td style='padding: 8px; border-bottom: 1px solid #ddd;'><strong>Total Amount:</strong></td>")
            .append("<td style='padding: 8px; border-bottom: 1px solid #ddd;'>$")
            .append(escapeHtml(request.getAmount().toString()))
            .append("</td></tr>");
        fullHtml.append("<tr><td style='padding: 8px; border-bottom: 1px solid #ddd;'><strong>Status:</strong></td>")
            .append("<td style='padding: 8px; border-bottom: 1px solid #ddd;'><span style='color: #d97706;'>Pending Confirmation</span></td></tr>");
        fullHtml.append("</table>");

        // Ticket Summary
        if (request.getTicketSummary() != null && !request.getTicketSummary().isEmpty()) {
            fullHtml.append("<h2 style='color: #1f4c8f;'>Ticket Summary</h2>");
            fullHtml.append("<table style='width: 100%; border-collapse: collapse; margin: 20px 0;'>");
            fullHtml.append("<thead><tr style='background-color: #f8f9fa;'>")
                .append("<th style='padding: 10px; text-align: left; border-bottom: 2px solid #ddd;'>Ticket Type</th>")
                .append("<th style='padding: 10px; text-align: center; border-bottom: 2px solid #ddd;'>Quantity</th>")
                .append("<th style='padding: 10px; text-align: right; border-bottom: 2px solid #ddd;'>Price</th>")
                .append("<th style='padding: 10px; text-align: right; border-bottom: 2px solid #ddd;'>Total</th>")
                .append("</tr></thead><tbody>");

            for (ManualPaymentConfirmationEmailJobRequest.TicketSummaryItem item : request.getTicketSummary()) {
                fullHtml.append("<tr>")
                    .append("<td style='padding: 10px; border-bottom: 1px solid #ddd;'>")
                    .append(escapeHtml(item.getTicketTypeName()))
                    .append("</td>")
                    .append("<td style='padding: 10px; text-align: center; border-bottom: 1px solid #ddd;'>")
                    .append(item.getQuantity())
                    .append("</td>")
                    .append("<td style='padding: 10px; text-align: right; border-bottom: 1px solid #ddd;'>$")
                    .append(escapeHtml(item.getPricePerUnit().toString()))
                    .append("</td>")
                    .append("<td style='padding: 10px; text-align: right; border-bottom: 1px solid #ddd;'>$")
                    .append(escapeHtml(item.getTotalAmount().toString()))
                    .append("</td>")
                    .append("</tr>");
            }

            fullHtml.append("<tr style='font-weight: bold;'>")
                .append("<td colspan='3' style='padding: 10px; text-align: right; border-top: 2px solid #ddd;'>Total:</td>")
                .append("<td style='padding: 10px; text-align: right; border-top: 2px solid #ddd;'>$")
                .append(escapeHtml(request.getAmount().toString()))
                .append("</td>")
                .append("</tr>");
            fullHtml.append("</tbody></table>");
        }

        // Payment Instructions
        if (request.getPaymentHandle() != null || request.getPaymentInstructions() != null) {
            fullHtml.append("<h2 style='color: #1f4c8f;'>Payment Instructions</h2>");
            fullHtml.append("<div style='background-color: #f8f9fa; padding: 15px; border-radius: 8px; margin: 20px 0;'>");
            boolean isCheck = "CHECK".equals(request.getPaymentMethod());
            fullHtml.append("<p><strong>Please send payment via ").append(escapeHtml(manualPaymentMethodLabel(request.getPaymentMethod()))).append(":</strong></p>");
            fullHtml.append("<ul>");
            if (request.getPaymentHandle() != null && !request.getPaymentHandle().isEmpty()) {
                fullHtml.append("<li><strong>").append(isCheck ? "Mail or hand in to:" : "Send to:").append("</strong> ")
                    .append(escapeHtml(request.getPaymentHandle())).append("</li>");
            }
            fullHtml.append("<li><strong>Amount:</strong> $").append(escapeHtml(request.getAmount().toString())).append("</li>");
            if (request.getPaymentInstructions() != null && !request.getPaymentInstructions().isEmpty()) {
                // Pay-to name (for example "Make check payable to: ...") and any organizer instructions.
                fullHtml.append("<li><strong>Instructions:</strong> ").append(escapeHtml(request.getPaymentInstructions())).append("</li>");
            }
            fullHtml.append("</ul>");
            fullHtml.append("</div>");
        }

        // Next Steps
        fullHtml.append("<h2 style='color: #1f4c8f;'>Next Steps</h2>");
        fullHtml.append("<p>Once you complete your payment, our team will verify the receipt and confirm your tickets. ")
            .append("You will receive a separate email with your tickets and QR code once payment is confirmed.</p>");

        fullHtml.append("<p><strong>Important:</strong> This is a payment request only. Your tickets will be issued after payment confirmation.</p>");

        fullHtml.append("<hr style='border: none; border-top: 1px solid #ddd; margin: 30px 0;' />");

        fullHtml.append("<p style='font-size: 0.9em; color: #666;'>")
            .append("If you have any questions, please contact us at [support email].<br/>")
            .append("Event: <a href='#'>").append(escapeHtml(request.getEventTitle())).append("</a>")
            .append("</p>");

        fullHtml.append("</div>");

        appendFullWidthTenantFooter(fullHtml, getTenantEmailFooterHtml(tenantId));

        fullHtml.append("</body></html>");
        return fullHtml.toString();
    }

    /**
     * Build HTML body for manual payment ticket email.
     * Includes QR code, ticket details, and event information.
     */
    public String buildManualPaymentTicketEmailBody(ManualPaymentTicketEmailJobRequest request) {
        String tenantId = request.getTenantId();

        StringBuilder fullHtml = new StringBuilder();
        fullHtml.append("<!DOCTYPE html><html><head><meta charset='UTF-8'></head><body>");

        appendFullBleedHeaderImage(
            fullHtml,
            resolveEventOrTenantEmailHeaderImageUrl(request.getEventId(), tenantId)
        );

        // Body content
        fullHtml.append("<div style='max-width: 600px; margin: 0 auto; padding: 20px; font-family: Arial, sans-serif; line-height: 1.6; color: #333;'>");

        fullHtml.append("<h1 style='color: #8b7d6b;'>Your Tickets</h1>");

        fullHtml.append("<p>Dear ").append(escapeHtml(request.getRecipientName())).append(",</p>");

        fullHtml.append("<p><strong>Your payment has been confirmed! Your tickets are ready.</strong></p>");

        fullHtml.append("<p>Thank you for your purchase for <strong>")
            .append(escapeHtml(request.getEventTitle()))
            .append("</strong>");
        if (request.getEventDate() != null && !request.getEventDate().isEmpty()) {
            fullHtml.append(" on ").append(escapeHtml(request.getEventDate()));
        }
        if (request.getEventTime() != null && !request.getEventTime().isEmpty()) {
            fullHtml.append(" at ").append(escapeHtml(request.getEventTime()));
        }
        fullHtml.append(".</p>");

        // QR Code Display
        if (request.getQrCodeImageUrl() != null && !request.getQrCodeImageUrl().isEmpty()) {
            fullHtml.append("<div style='text-align: center; margin: 30px 0;'>");
            fullHtml.append("<img src='")
                .append(escapeHtml(request.getQrCodeImageUrl()))
                .append("' alt='QR Code for ")
                .append(escapeHtml(request.getEventTitle()))
                .append(" - ")
                .append(escapeHtml(request.getTransactionReference()))
                .append("' style='max-width: 300px; height: auto; border: 2px solid #ddd; padding: 10px; background-color: #fff;' />");
            fullHtml.append("<p style='margin-top: 10px; font-weight: bold;'>Present this QR code at the event for entry</p>");
            fullHtml.append("</div>");
        }

        // Ticket Details
        fullHtml.append("<h2 style='color: #1f4c8f;'>Ticket Details</h2>");
        fullHtml.append("<table style='width: 100%; border-collapse: collapse; margin: 20px 0;'>");
        if (request.getTransactionReference() != null && !request.getTransactionReference().isEmpty()) {
            fullHtml.append("<tr><td style='padding: 8px; border-bottom: 1px solid #ddd;'><strong>Transaction Reference:</strong></td>")
                .append("<td style='padding: 8px; border-bottom: 1px solid #ddd;'>")
                .append(escapeHtml(request.getTransactionReference()))
                .append("</td></tr>");
        }
        fullHtml.append("<tr><td style='padding: 8px; border-bottom: 1px solid #ddd;'><strong>Payment Status:</strong></td>")
            .append("<td style='padding: 8px; border-bottom: 1px solid #ddd;'><span style='color: #059669; font-weight: bold;'>Confirmed</span></td></tr>");
        fullHtml.append("</table>");

        // Ticket Items
        if (request.getTicketItems() != null && !request.getTicketItems().isEmpty()) {
            fullHtml.append("<h2 style='color: #1f4c8f;'>Ticket Summary</h2>");
            fullHtml.append("<table style='width: 100%; border-collapse: collapse; margin: 20px 0;'>");
            fullHtml.append("<thead><tr style='background-color: #f8f9fa;'>")
                .append("<th style='padding: 10px; text-align: left; border-bottom: 2px solid #ddd;'>Ticket Type</th>")
                .append("<th style='padding: 10px; text-align: center; border-bottom: 2px solid #ddd;'>Quantity</th>")
                .append("<th style='padding: 10px; text-align: right; border-bottom: 2px solid #ddd;'>Price</th>")
                .append("<th style='padding: 10px; text-align: right; border-bottom: 2px solid #ddd;'>Total</th>")
                .append("</tr></thead><tbody>");

            for (ManualPaymentTicketEmailJobRequest.TicketItem item : request.getTicketItems()) {
                fullHtml.append("<tr>")
                    .append("<td style='padding: 10px; border-bottom: 1px solid #ddd;'>")
                    .append(escapeHtml(item.getTicketTypeName()))
                    .append("</td>")
                    .append("<td style='padding: 10px; text-align: center; border-bottom: 1px solid #ddd;'>")
                    .append(item.getQuantity())
                    .append("</td>")
                    .append("<td style='padding: 10px; text-align: right; border-bottom: 1px solid #ddd;'>$")
                    .append(escapeHtml(item.getPricePerUnit().toString()))
                    .append("</td>")
                    .append("<td style='padding: 10px; text-align: right; border-bottom: 1px solid #ddd;'>$")
                    .append(escapeHtml(item.getTotalAmount().toString()))
                    .append("</td>")
                    .append("</tr>");
            }

            fullHtml.append("<tr style='font-weight: bold;'>")
                .append("<td colspan='3' style='padding: 10px; text-align: right; border-top: 2px solid #ddd;'>Total:</td>")
                .append("<td style='padding: 10px; text-align: right; border-top: 2px solid #ddd;'>$")
                .append(escapeHtml(request.getTotalAmount().toString()))
                .append("</td>")
                .append("</tr>");
            fullHtml.append("</tbody></table>");
        }

        // Event Information
        if (request.getEventLocation() != null || request.getEventAddress() != null) {
            fullHtml.append("<h2 style='color: #1f4c8f;'>Event Information</h2>");
            fullHtml.append("<table style='width: 100%; border-collapse: collapse; margin: 20px 0;'>");
            if (request.getEventDate() != null && !request.getEventDate().isEmpty()) {
                fullHtml.append("<tr><td style='padding: 8px; border-bottom: 1px solid #ddd;'><strong>Date:</strong></td>")
                    .append("<td style='padding: 8px; border-bottom: 1px solid #ddd;'>")
                    .append(escapeHtml(request.getEventDate()))
                    .append("</td></tr>");
            }
            if (request.getEventTime() != null && !request.getEventTime().isEmpty()) {
                fullHtml.append("<tr><td style='padding: 8px; border-bottom: 1px solid #ddd;'><strong>Time:</strong></td>")
                    .append("<td style='padding: 8px; border-bottom: 1px solid #ddd;'>")
                    .append(escapeHtml(request.getEventTime()))
                    .append("</td></tr>");
            }
            if (request.getEventLocation() != null && !request.getEventLocation().isEmpty()) {
                fullHtml.append("<tr><td style='padding: 8px; border-bottom: 1px solid #ddd;'><strong>Location:</strong></td>")
                    .append("<td style='padding: 8px; border-bottom: 1px solid #ddd;'>")
                    .append(escapeHtml(request.getEventLocation()))
                    .append("</td></tr>");
            }
            if (request.getEventAddress() != null && !request.getEventAddress().isEmpty()) {
                fullHtml.append("<tr><td style='padding: 8px; border-bottom: 1px solid #ddd;'><strong>Address:</strong></td>")
                    .append("<td style='padding: 8px; border-bottom: 1px solid #ddd;'>")
                    .append(escapeHtml(request.getEventAddress()))
                    .append("</td></tr>");
            }
            fullHtml.append("</table>");
        }

        // Important Instructions
        fullHtml.append("<h2 style='color: #1f4c8f;'>Important Instructions</h2>");
        fullHtml.append("<ul>");
        fullHtml.append("<li>Please bring this QR code to the event.</li>");
        fullHtml.append("<li>Each attendee must have their own QR code (if multiple tickets).</li>");
        fullHtml.append("<li>QR code is valid for entry only.</li>");
        fullHtml.append("</ul>");

        fullHtml.append("<hr style='border: none; border-top: 1px solid #ddd; margin: 30px 0;' />");

        fullHtml.append("<p style='font-size: 0.9em; color: #666;'>")
            .append("Event organizer contact information<br/>")
            .append("Event: <a href='#'>").append(escapeHtml(request.getEventTitle())).append("</a>")
            .append("</p>");

        fullHtml.append("</div>");

        appendFullWidthTenantFooter(fullHtml, getTenantEmailFooterHtml(tenantId));

        fullHtml.append("</body></html>");
        return fullHtml.toString();
    }

    /**
     * Build HTML body for donation confirmation email.
     * Includes donation details, event information, and QR code if available.
     */
    public String buildDonationConfirmationEmailBody(
        Long eventId,
        Long donationId,
        String transactionReference,
        java.math.BigDecimal amount,
        String recipientEmail,
        String firstName,
        String lastName,
        String eventTitle,
        String qrCodeImageUrl,
        String tenantId
    ) {
        StringBuilder fullHtml = new StringBuilder();
        fullHtml.append("<!DOCTYPE html><html><head><meta charset='UTF-8'></head><body>");

        // Header image
        String headerImageUrl = getTenantEmailHeaderImageUrl(tenantId);
        if (headerImageUrl != null && !headerImageUrl.isEmpty()) {
            fullHtml.append("<div style='text-align: center; margin-bottom: 20px;'>")
                .append("<img src='")
                .append(headerImageUrl)
                .append("' alt='Header' style='max-width: 100%; height: auto;' />")
                .append("</div>");
        }

        // Body content
        fullHtml.append("<div style='max-width: 600px; margin: 0 auto; padding: 20px; font-family: Arial, sans-serif; line-height: 1.6; color: #333;'>");

        fullHtml.append("<h1 style='color: #8b7d6b;'>Thank You for Your Donation!</h1>");

        String recipientName = (firstName != null && !firstName.isEmpty() && lastName != null && !lastName.isEmpty())
            ? firstName + " " + lastName
            : (firstName != null && !firstName.isEmpty() ? firstName : "Valued Donor");

        fullHtml.append("<p>Dear ").append(escapeHtml(recipientName)).append(",</p>");

        fullHtml.append("<p>We are deeply grateful for your generous donation");
        if (eventTitle != null && !eventTitle.isEmpty()) {
            fullHtml.append(" to <strong>").append(escapeHtml(eventTitle)).append("</strong>");
        }
        fullHtml.append(". Your support makes a meaningful difference and helps us continue our mission.</p>");

        // Donation Details
        fullHtml.append("<h2 style='color: #1f4c8f;'>Donation Details</h2>");
        fullHtml.append("<table style='width: 100%; border-collapse: collapse; margin: 20px 0;'>");
        if (transactionReference != null && !transactionReference.isEmpty()) {
            fullHtml.append("<tr><td style='padding: 8px; border-bottom: 1px solid #ddd;'><strong>Transaction Reference:</strong></td>")
                .append("<td style='padding: 8px; border-bottom: 1px solid #ddd;'>")
                .append(escapeHtml(transactionReference))
                .append("</td></tr>");
        }
        fullHtml.append("<tr><td style='padding: 8px; border-bottom: 1px solid #ddd;'><strong>Donation Amount:</strong></td>")
            .append("<td style='padding: 8px; border-bottom: 1px solid #ddd;'><strong style='color: #059669; font-size: 1.2em;'>$")
            .append(escapeHtml(amount.toString()))
            .append("</strong></td></tr>");
        fullHtml.append("<tr><td style='padding: 8px; border-bottom: 1px solid #ddd;'><strong>Status:</strong></td>")
            .append("<td style='padding: 8px; border-bottom: 1px solid #ddd;'><span style='color: #059669; font-weight: bold;'>Confirmed</span></td></tr>");
        fullHtml.append("</table>");

        // QR Code Display (if available)
        if (qrCodeImageUrl != null && !qrCodeImageUrl.isEmpty()) {
            fullHtml.append("<div style='text-align: center; margin: 30px 0;'>");
            fullHtml.append("<img src='")
                .append(escapeHtml(qrCodeImageUrl))
                .append("' alt='QR Code for Donation")
                .append(eventTitle != null ? " - " + escapeHtml(eventTitle) : "")
                .append("' style='max-width: 300px; height: auto; border: 2px solid #ddd; padding: 10px; background-color: #fff;' />");
            fullHtml.append("<p style='margin-top: 10px; font-weight: bold;'>Present this QR code at the event for verification</p>");
            fullHtml.append("</div>");
        }

        // Event Information (if available)
        if (eventTitle != null && !eventTitle.isEmpty()) {
            fullHtml.append("<h2 style='color: #1f4c8f;'>Event Information</h2>");
            fullHtml.append("<p><strong>").append(escapeHtml(eventTitle)).append("</strong></p>");
        }

        // Tax Receipt Information
        fullHtml.append("<h2 style='color: #1f4c8f;'>Tax Receipt</h2>");
        fullHtml.append("<p>This email serves as your donation receipt. Please keep this email for your records.</p>");
        fullHtml.append("<p><strong>Donation Date:</strong> ").append(java.time.ZonedDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("MMMM dd, yyyy"))).append("</p>");
        fullHtml.append("<p><strong>Donation Amount:</strong> $").append(escapeHtml(amount.toString())).append("</p>");

        fullHtml.append("<hr style='border: none; border-top: 1px solid #ddd; margin: 30px 0;' />");

        fullHtml.append("<p style='font-size: 0.9em; color: #666;'>")
            .append("If you have any questions about your donation, please contact us.<br/>");
        if (eventTitle != null && !eventTitle.isEmpty()) {
            fullHtml.append("Event: <a href='#'>").append(escapeHtml(eventTitle)).append("</a>");
        }
        fullHtml.append("</p>");

        fullHtml.append("</div>");

        // Footer HTML
        appendFullWidthTenantFooter(fullHtml, getTenantEmailFooterHtml(tenantId));

        fullHtml.append("</body></html>");
        return fullHtml.toString();
    }

    /**
     * Build HTML body for event competition registration confirmation email.
     */
    public String buildEventCompetitionRegistrationConfirmationEmailBody(
        String participantName,
        String competitionName,
        java.math.BigDecimal feeAmount,
        String eventTitle,
        String tenantId
    ) {
        StringBuilder fullHtml = new StringBuilder();
        fullHtml.append("<!DOCTYPE html><html><head><meta charset='UTF-8'></head><body>");

        String headerImageUrl = getTenantEmailHeaderImageUrl(tenantId);
        if (headerImageUrl != null && !headerImageUrl.isEmpty()) {
            fullHtml.append("<div style='text-align: center; margin-bottom: 20px;'>")
                .append("<img src='")
                .append(headerImageUrl)
                .append("' alt='Header' style='max-width: 100%; height: auto;' />")
                .append("</div>");
        }

        fullHtml.append("<div style='max-width: 600px; margin: 0 auto; padding: 20px; font-family: Arial, sans-serif; line-height: 1.6; color: #333;'>");
        fullHtml.append("<h1 style='color: #1f4c8f;'>Competition Registration Confirmed</h1>");
        fullHtml.append("<p>Dear ").append(escapeHtml(participantName)).append(",</p>");
        fullHtml.append("<p>Your registration has been confirmed");
        if (eventTitle != null && !eventTitle.isEmpty()) {
            fullHtml.append(" for <strong>").append(escapeHtml(eventTitle)).append("</strong>");
        }
        fullHtml.append(".</p>");

        fullHtml.append("<h2 style='color: #1f4c8f;'>Registration Details</h2>");
        fullHtml.append("<table style='width: 100%; border-collapse: collapse; margin: 20px 0;'>");
        fullHtml.append("<tr><td style='padding: 8px; border-bottom: 1px solid #ddd;'><strong>Competition:</strong></td>")
            .append("<td style='padding: 8px; border-bottom: 1px solid #ddd;'>")
            .append(escapeHtml(competitionName))
            .append("</td></tr>");
        if (feeAmount != null) {
            fullHtml.append("<tr><td style='padding: 8px; border-bottom: 1px solid #ddd;'><strong>Fee Paid:</strong></td>")
                .append("<td style='padding: 8px; border-bottom: 1px solid #ddd;'>$")
                .append(escapeHtml(feeAmount.toString()))
                .append("</td></tr>");
        }
        fullHtml.append("<tr><td style='padding: 8px; border-bottom: 1px solid #ddd;'><strong>Status:</strong></td>")
            .append("<td style='padding: 8px; border-bottom: 1px solid #ddd;'><span style='color: #059669; font-weight: bold;'>Confirmed</span></td></tr>");
        fullHtml.append("</table>");

        fullHtml.append("<p>We look forward to seeing you at the competition. Good luck!</p>");
        fullHtml.append("</div>");

        appendTenantFooter(fullHtml, tenantId);
        fullHtml.append("</body></html>");
        return fullHtml.toString();
    }

    /**
     * Build HTML body for winners-published notification email.
     */
    public String buildEventCompetitionWinnersPublishedEmailBody(
        String eventTitle,
        String winnersUrl,
        java.util.List<EventCompetitionWinnerHighlight> highlights,
        String tenantId
    ) {
        StringBuilder fullHtml = new StringBuilder();
        fullHtml.append("<!DOCTYPE html><html><head><meta charset='UTF-8'></head><body>");

        String headerImageUrl = getTenantEmailHeaderImageUrl(tenantId);
        if (headerImageUrl != null && !headerImageUrl.isEmpty()) {
            fullHtml.append("<div style='text-align: center; margin-bottom: 20px;'>")
                .append("<img src='")
                .append(headerImageUrl)
                .append("' alt='Header' style='max-width: 100%; height: auto;' />")
                .append("</div>");
        }

        fullHtml.append("<div style='max-width: 600px; margin: 0 auto; padding: 20px; font-family: Arial, sans-serif; line-height: 1.6; color: #333;'>");
        fullHtml.append("<h1 style='color: #1f4c8f;'>Competition Results Published</h1>");
        if (eventTitle != null && !eventTitle.isEmpty()) {
            fullHtml.append("<p>The results for <strong>").append(escapeHtml(eventTitle)).append("</strong> are now available.</p>");
        } else {
            fullHtml.append("<p>Competition results are now available.</p>");
        }

        if (highlights != null && !highlights.isEmpty()) {
            fullHtml.append("<h2 style='color: #1f4c8f;'>Top Placements</h2>");
            fullHtml.append("<table style='width: 100%; border-collapse: collapse; margin: 20px 0;'>");
            fullHtml.append("<tr style='background-color: #f0f7ff;'>")
                .append("<th style='padding: 8px; text-align: left; border-bottom: 2px solid #0066cc;'>Competition</th>")
                .append("<th style='padding: 8px; text-align: left; border-bottom: 2px solid #0066cc;'>Place</th>")
                .append("<th style='padding: 8px; text-align: left; border-bottom: 2px solid #0066cc;'>Winner</th>")
                .append("</tr>");
            for (EventCompetitionWinnerHighlight highlight : highlights) {
                String placeLabel = highlight.getPlacementLabel() != null && !highlight.getPlacementLabel().isEmpty()
                    ? highlight.getPlacementLabel()
                    : (highlight.getPlacement() != null ? "#" + highlight.getPlacement() : "-");
                fullHtml.append("<tr>")
                    .append("<td style='padding: 8px; border-bottom: 1px solid #ddd;'>")
                    .append(escapeHtml(highlight.getCompetitionName()))
                    .append("</td>")
                    .append("<td style='padding: 8px; border-bottom: 1px solid #ddd;'>")
                    .append(escapeHtml(placeLabel))
                    .append("</td>")
                    .append("<td style='padding: 8px; border-bottom: 1px solid #ddd;'>")
                    .append(escapeHtml(highlight.getDisplayName()))
                    .append("</td>")
                    .append("</tr>");
            }
            fullHtml.append("</table>");
        }

        if (winnersUrl != null && !winnersUrl.isEmpty()) {
            fullHtml.append("<p style='text-align: center; margin: 30px 0;'>")
                .append("<a href='")
                .append(escapeHtml(winnersUrl))
                .append("' style='background-color: #0066cc; color: white; padding: 12px 24px; text-decoration: none; border-radius: 4px; font-weight: bold;'>View Full Results</a>")
                .append("</p>");
        }
        fullHtml.append("</div>");

        appendTenantFooter(fullHtml, tenantId);
        fullHtml.append("</body></html>");
        return fullHtml.toString();
    }

    /**
     * Build HTML body for event competition registration summary report email.
     */
    public String buildEventCompetitionRegistrationSummaryEmailBody(
        String eventTitle,
        java.util.List<EventCompetitionSummaryRow> summaryRows,
        long totalRegistrations,
        String tenantId
    ) {
        StringBuilder fullHtml = new StringBuilder();
        fullHtml.append("<!DOCTYPE html><html><head><meta charset='UTF-8'></head><body>");

        String headerImageUrl = getTenantEmailHeaderImageUrl(tenantId);
        if (headerImageUrl != null && !headerImageUrl.isEmpty()) {
            fullHtml.append("<div style='text-align: center; margin-bottom: 20px;'>")
                .append("<img src='")
                .append(headerImageUrl)
                .append("' alt='Header' style='max-width: 100%; height: auto;' />")
                .append("</div>");
        }

        fullHtml.append("<div style='max-width: 700px; margin: 0 auto; padding: 20px; font-family: Arial, sans-serif; line-height: 1.6; color: #333;'>");
        fullHtml.append("<h1 style='color: #1f4c8f;'>Competition Registration Summary</h1>");
        if (eventTitle != null && !eventTitle.isEmpty()) {
            fullHtml.append("<p>Registration summary for <strong>").append(escapeHtml(eventTitle)).append("</strong>.</p>");
        }
        fullHtml.append("<p><strong>Total confirmed registrations:</strong> ").append(totalRegistrations).append("</p>");

        if (summaryRows != null && !summaryRows.isEmpty()) {
            fullHtml.append("<table style='width: 100%; border-collapse: collapse; margin: 20px 0;'>");
            fullHtml.append("<tr style='background-color: #f0f7ff;'>")
                .append("<th style='padding: 8px; text-align: left; border-bottom: 2px solid #0066cc;'>Competition</th>")
                .append("<th style='padding: 8px; text-align: right; border-bottom: 2px solid #0066cc;'>Confirmed</th>")
                .append("<th style='padding: 8px; text-align: right; border-bottom: 2px solid #0066cc;'>Pending</th>")
                .append("<th style='padding: 8px; text-align: right; border-bottom: 2px solid #0066cc;'>Cancelled</th>")
                .append("<th style='padding: 8px; text-align: right; border-bottom: 2px solid #0066cc;'>Total Fees</th>")
                .append("</tr>");
            for (EventCompetitionSummaryRow row : summaryRows) {
                fullHtml.append("<tr>")
                    .append("<td style='padding: 8px; border-bottom: 1px solid #ddd;'>")
                    .append(escapeHtml(row.getCompetitionName()))
                    .append("</td>")
                    .append("<td style='padding: 8px; border-bottom: 1px solid #ddd; text-align: right;'>")
                    .append(row.getConfirmedCount() != null ? row.getConfirmedCount() : 0)
                    .append("</td>")
                    .append("<td style='padding: 8px; border-bottom: 1px solid #ddd; text-align: right;'>")
                    .append(row.getPendingCount() != null ? row.getPendingCount() : 0)
                    .append("</td>")
                    .append("<td style='padding: 8px; border-bottom: 1px solid #ddd; text-align: right;'>")
                    .append(row.getCancelledCount() != null ? row.getCancelledCount() : 0)
                    .append("</td>")
                    .append("<td style='padding: 8px; border-bottom: 1px solid #ddd; text-align: right;'>$")
                    .append(row.getTotalFees() != null ? escapeHtml(row.getTotalFees().toString()) : "0.00")
                    .append("</td>")
                    .append("</tr>");
            }
            fullHtml.append("</table>");
        } else {
            fullHtml.append("<p>No registration data found for this event.</p>");
        }
        fullHtml.append("</div>");

        appendTenantFooter(fullHtml, tenantId);
        fullHtml.append("</body></html>");
        return fullHtml.toString();
    }

    /**
     * Apply template placeholders for competition emails.
     */
    public String applyCompetitionTemplatePlaceholders(
        String content,
        String participantName,
        String competitionName,
        java.math.BigDecimal feeAmount,
        String eventTitle,
        String winnersUrl
    ) {
        if (content == null) {
            return "";
        }
        String result = content;
        result = result.replace("{{participantName}}", participantName != null ? participantName : "");
        result = result.replace("{{competitionName}}", competitionName != null ? competitionName : "");
        result = result.replace("{{feeAmount}}", feeAmount != null ? feeAmount.toString() : "");
        result = result.replace("{{eventTitle}}", eventTitle != null ? eventTitle : "");
        result = result.replace("{{winnersUrl}}", winnersUrl != null ? winnersUrl : "");
        return result;
    }

    private void appendTenantFooter(StringBuilder fullHtml, String tenantId) {
        appendFullWidthTenantFooter(fullHtml, getTenantEmailFooterHtml(tenantId));
    }

    /** Buyer-facing name for a manual payment method code, for example ZELLE_MANUAL to Zelle. */
    private static String manualPaymentMethodLabel(String code) {
        if (code == null) {
            return "the selected method";
        }
        switch (code) {
            case "ZELLE_MANUAL":
                return "Zelle";
            case "VENMO_MANUAL":
                return "Venmo";
            case "CASH_APP_MANUAL":
                return "Cash App";
            case "CASH":
                return "Cash";
            case "CHECK":
                return "Check";
            case "OTHER_MANUAL":
                return "Other";
            default:
                return code;
        }
    }
}

