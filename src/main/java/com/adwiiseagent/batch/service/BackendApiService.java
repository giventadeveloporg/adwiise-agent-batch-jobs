package com.adwiiseagent.batch.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.*;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.RestTemplate;

import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;

/**
 * Service for interacting with the backend API.
 * Handles JWT authentication and transaction updates.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class BackendApiService {

    private final RestTemplate restTemplate;
    private final ObjectMapper objectMapper;

    @Value("${backend.api.base-url:http://localhost:8080}")
    private String backendApiBaseUrl;

    @Value("${backend.api.jwt.username:}")
    private String jwtUsername;

    @Value("${backend.api.jwt.password:}")
    private String jwtPassword;

    @Value("${backend.api.jwt.cache-ttl-seconds:3600}")
    private long jwtCacheTtlSeconds;

    private String cachedJwtToken;
    private Instant jwtTokenExpiry;

    /**
     * Get JWT token for backend API authentication.
     * Caches the token for the configured TTL period.
     */
    public String getJwtToken() {
        // Check if cached token is still valid
        if (cachedJwtToken != null && jwtTokenExpiry != null && Instant.now().isBefore(jwtTokenExpiry)) {
            log.debug("Using cached JWT token");
            return cachedJwtToken;
        }

        // Validate credentials are configured
        if (jwtUsername == null || jwtUsername.trim().isEmpty()) {
            log.error("JWT username is not configured. Please set backend.api.jwt.username or API_JWT_USER environment variable.");
            throw new IllegalStateException("JWT username is not configured. Please set backend.api.jwt.username or API_JWT_USER environment variable.");
        }
        if (jwtPassword == null || jwtPassword.trim().isEmpty()) {
            log.error("JWT password is not configured. Please set backend.api.jwt.password or API_JWT_PASS environment variable.");
            throw new IllegalStateException("JWT password is not configured. Please set backend.api.jwt.password or API_JWT_PASS environment variable.");
        }

        log.info("Authenticating with backend API to get JWT token");
        String url = backendApiBaseUrl + "/api/authenticate";

        try {
            Map<String, Object> requestBody = new HashMap<>();
            requestBody.put("username", jwtUsername.trim());
            requestBody.put("password", jwtPassword.trim());
            requestBody.put("rememberMe", true);

            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_JSON);

            HttpEntity<Map<String, Object>> request = new HttpEntity<>(requestBody, headers);

            ResponseEntity<JsonNode> response = restTemplate.exchange(
                url,
                HttpMethod.POST,
                request,
                JsonNode.class
            );

            if (response.getStatusCode().is2xxSuccessful() && response.getBody() != null) {
                JsonNode body = response.getBody();
                String token = null;

                // Try different possible field names for JWT token
                if (body.has("id_token")) {
                    token = body.get("id_token").asText();
                } else if (body.has("token")) {
                    token = body.get("token").asText();
                } else if (body.has("jwt")) {
                    token = body.get("jwt").asText();
                } else if (body.has("access_token")) {
                    token = body.get("access_token").asText();
                }

                if (token != null && !token.isEmpty()) {
                    cachedJwtToken = token;
                    jwtTokenExpiry = Instant.now().plusSeconds(jwtCacheTtlSeconds);
                    log.info("Successfully obtained JWT token, cached for {} seconds", jwtCacheTtlSeconds);
                    return token;
                } else {
                    log.error("JWT token not found in authentication response: {}", body);
                    throw new RuntimeException("JWT token not found in authentication response");
                }
            } else {
                log.error("Failed to authenticate with backend API: {}", response.getStatusCode());
                throw new RuntimeException("Failed to authenticate with backend API: " + response.getStatusCode());
            }
        } catch (HttpClientErrorException | HttpServerErrorException e) {
            log.error("HTTP error during JWT authentication: {} - {}", e.getStatusCode(), e.getResponseBodyAsString());
            throw new RuntimeException("JWT authentication failed: " + e.getStatusCode(), e);
        } catch (Exception e) {
            log.error("Error during JWT authentication: {}", e.getMessage(), e);
            throw new RuntimeException("JWT authentication failed", e);
        }
    }

    /**
     * Update transaction with Stripe fee, tax, and net payout amounts.
     *
     * @param transactionId The transaction ID
     * @param stripeFeeAmount The Stripe fee amount (can be null)
     * @param stripeAmountTax The Stripe tax amount (can be null)
     * @param netPayoutAmount The net payout amount (can be null)
     * @return true if update was successful, false otherwise
     */
    public boolean updateTransaction(Long transactionId, java.math.BigDecimal stripeFeeAmount, java.math.BigDecimal stripeAmountTax, java.math.BigDecimal netPayoutAmount) {
        String url = backendApiBaseUrl + "/api/event-ticket-transactions/" + transactionId;
        String jwtToken = getJwtToken();

        try {
            Map<String, Object> requestBody = new HashMap<>();
            if (stripeFeeAmount != null) {
                requestBody.put("stripeFeeAmount", stripeFeeAmount);
            }
            if (stripeAmountTax != null) {
                requestBody.put("stripeAmountTax", stripeAmountTax);
            }
            if (netPayoutAmount != null) {
                requestBody.put("netPayoutAmount", netPayoutAmount);
            }

            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.parseMediaType("application/merge-patch+json"));
            headers.setBearerAuth(jwtToken);

            HttpEntity<Map<String, Object>> request = new HttpEntity<>(requestBody, headers);

            ResponseEntity<Void> response = restTemplate.exchange(
                url,
                HttpMethod.PATCH,
                request,
                Void.class
            );

            if (response.getStatusCode().is2xxSuccessful()) {
                log.debug("Successfully updated transaction {} with fee: {}, tax: {}, netPayout: {}",
                    transactionId, stripeFeeAmount, stripeAmountTax, netPayoutAmount);
                return true;
            } else {
                log.warn("Unexpected status code when updating transaction {}: {}",
                    transactionId, response.getStatusCode());
                return false;
            }
        } catch (HttpClientErrorException.Unauthorized e) {
            // JWT token expired, clear cache and retry once
            log.warn("JWT token expired, clearing cache and retrying");
            cachedJwtToken = null;
            jwtTokenExpiry = null;
            return updateTransaction(transactionId, stripeFeeAmount, stripeAmountTax, netPayoutAmount);
        } catch (HttpClientErrorException.NotFound e) {
            log.warn("Transaction {} not found in backend: {}", transactionId, e.getResponseBodyAsString());
            return false;
        } catch (HttpClientErrorException | HttpServerErrorException e) {
            log.error("HTTP error updating transaction {}: {} - {}",
                transactionId, e.getStatusCode(), e.getResponseBodyAsString());
            return false;
        } catch (Exception e) {
            log.error("Error updating transaction {}: {}", transactionId, e.getMessage(), e);
            return false;
        }
    }

    /**
     * Fetch manual payment request details from backend API.
     *
     * @param paymentRequestId The payment request ID
     * @return JsonNode containing payment request data, or null if not found
     */
    public JsonNode getManualPaymentRequest(Long paymentRequestId) {
        String url = backendApiBaseUrl + "/api/manual-payments/" + paymentRequestId;
        String jwtToken = getJwtToken();

        try {
            HttpHeaders headers = new HttpHeaders();
            headers.setBearerAuth(jwtToken);

            HttpEntity<Void> request = new HttpEntity<>(headers);

            ResponseEntity<JsonNode> response = restTemplate.exchange(
                url,
                HttpMethod.GET,
                request,
                JsonNode.class
            );

            if (response.getStatusCode().is2xxSuccessful() && response.getBody() != null) {
                log.debug("Successfully fetched manual payment request {}", paymentRequestId);
                return response.getBody();
            } else {
                log.warn("Unexpected status code when fetching manual payment request {}: {}",
                    paymentRequestId, response.getStatusCode());
                return null;
            }
        } catch (HttpClientErrorException.Unauthorized e) {
            log.warn("JWT token expired, clearing cache and retrying");
            cachedJwtToken = null;
            jwtTokenExpiry = null;
            return getManualPaymentRequest(paymentRequestId);
        } catch (HttpClientErrorException.NotFound e) {
            log.warn("Manual payment request {} not found in backend: {}", paymentRequestId, e.getResponseBodyAsString());
            return null;
        } catch (HttpClientErrorException | HttpServerErrorException e) {
            log.error("HTTP error fetching manual payment request {}: {} - {}",
                paymentRequestId, e.getStatusCode(), e.getResponseBodyAsString());
            return null;
        } catch (Exception e) {
            log.error("Error fetching manual payment request {}: {}", paymentRequestId, e.getMessage(), e);
            return null;
        }
    }

    /**
     * Fetch event details from backend API.
     *
     * @param eventId The event ID
     * @return JsonNode containing event data, or null if not found
     */
    public JsonNode getEventDetails(Long eventId) {
        String url = backendApiBaseUrl + "/api/event-details/" + eventId;
        String jwtToken = getJwtToken();

        try {
            HttpHeaders headers = new HttpHeaders();
            headers.setBearerAuth(jwtToken);

            HttpEntity<Void> request = new HttpEntity<>(headers);

            ResponseEntity<JsonNode> response = restTemplate.exchange(
                url,
                HttpMethod.GET,
                request,
                JsonNode.class
            );

            if (response.getStatusCode().is2xxSuccessful() && response.getBody() != null) {
                log.debug("Successfully fetched event details {}", eventId);
                return response.getBody();
            } else {
                log.warn("Unexpected status code when fetching event details {}: {}",
                    eventId, response.getStatusCode());
                return null;
            }
        } catch (HttpClientErrorException.Unauthorized e) {
            log.warn("JWT token expired, clearing cache and retrying");
            cachedJwtToken = null;
            jwtTokenExpiry = null;
            return getEventDetails(eventId);
        } catch (HttpClientErrorException.NotFound e) {
            log.warn("Event details {} not found in backend: {}", eventId, e.getResponseBodyAsString());
            return null;
        } catch (HttpClientErrorException | HttpServerErrorException e) {
            log.error("HTTP error fetching event details {}: {} - {}",
                eventId, e.getStatusCode(), e.getResponseBodyAsString());
            return null;
        } catch (Exception e) {
            log.error("Error fetching event details {}: {}", eventId, e.getMessage(), e);
            return null;
        }
    }

    /**
     * Fetch event ticket transaction details from backend API.
     *
     * @param transactionId The transaction ID
     * @return JsonNode containing transaction data, or null if not found
     */
    public JsonNode getEventTicketTransaction(Long transactionId) {
        String url = backendApiBaseUrl + "/api/event-ticket-transactions/" + transactionId;
        String jwtToken = getJwtToken();

        try {
            HttpHeaders headers = new HttpHeaders();
            headers.setBearerAuth(jwtToken);

            HttpEntity<Void> request = new HttpEntity<>(headers);

            ResponseEntity<JsonNode> response = restTemplate.exchange(
                url,
                HttpMethod.GET,
                request,
                JsonNode.class
            );

            if (response.getStatusCode().is2xxSuccessful() && response.getBody() != null) {
                log.debug("Successfully fetched event ticket transaction {}", transactionId);
                return response.getBody();
            } else {
                log.warn("Unexpected status code when fetching event ticket transaction {}: {}",
                    transactionId, response.getStatusCode());
                return null;
            }
        } catch (HttpClientErrorException.Unauthorized e) {
            log.warn("JWT token expired, clearing cache and retrying");
            cachedJwtToken = null;
            jwtTokenExpiry = null;
            return getEventTicketTransaction(transactionId);
        } catch (HttpClientErrorException.NotFound e) {
            log.warn("Event ticket transaction {} not found in backend: {}", transactionId, e.getResponseBodyAsString());
            return null;
        } catch (HttpClientErrorException | HttpServerErrorException e) {
            log.error("HTTP error fetching event ticket transaction {}: {} - {}",
                transactionId, e.getStatusCode(), e.getResponseBodyAsString());
            return null;
        } catch (Exception e) {
            log.error("Error fetching event ticket transaction {}: {}", transactionId, e.getMessage(), e);
            return null;
        }
    }

    /**
     * Ask the service to read image words with Bedrock and store them on the row.
     */
    public int refreshImageSearchText(String entityType, long entityId) {
        String url = backendApiBaseUrl + "/api/image-search-text";
        String jwtToken = getJwtToken();
        Map<String, Object> requestBody = new HashMap<>();
        requestBody.put("entityType", entityType);
        requestBody.put("entityId", entityId);
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setBearerAuth(jwtToken);
        ResponseEntity<String> response = restTemplate.exchange(
            url,
            HttpMethod.POST,
            new HttpEntity<>(requestBody, headers),
            String.class
        );
        if (!response.getStatusCode().is2xxSuccessful() || response.getBody() == null) {
            throw new IllegalStateException("Image search text failed for " + entityType + " " + entityId);
        }
        try {
            JsonNode body = objectMapper.readTree(response.getBody());
            return body.path("words").asInt(0);
        } catch (Exception e) {
            throw new IllegalStateException("Image search text response was not readable", e);
        }
    }

    /**
     * Ask the service to copy every connected Calendly account's bookings and mark past appointments COMPLETED.
     * Returns the service's summary (synced, failed, markedCompleted).
     */
    public Map<String, Object> reconcileCalendlyBookings() {
        String url = backendApiBaseUrl + "/api/profile-booking-integrations/calendly/reconcile-all";
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setBearerAuth(getJwtToken());
        ResponseEntity<String> response = restTemplate.exchange(url, HttpMethod.POST, new HttpEntity<>("{}", headers), String.class);
        if (!response.getStatusCode().is2xxSuccessful() || response.getBody() == null) {
            throw new IllegalStateException("Calendly reconcile returned " + response.getStatusCode());
        }
        try {
            return objectMapper.readValue(response.getBody(), new com.fasterxml.jackson.core.type.TypeReference<Map<String, Object>>() {});
        } catch (Exception e) {
            throw new IllegalStateException("Calendly reconcile response was not readable", e);
        }
    }

    /**
     * CONFIRMED facility bookings with startAt in [from, to] for reminder emails.
     */
    @SuppressWarnings("unchecked")
    public java.util.List<Map<String, Object>> listFacilityBookingsForReminder(String fromIso, String toIso) {
        String url =
            backendApiBaseUrl +
            "/api/facility-bookings?status.equals=CONFIRMED&startAt.greaterThanOrEqual=" +
            fromIso +
            "&startAt.lessThanOrEqual=" +
            toIso +
            "&size=200&sort=startAt,asc";
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(getJwtToken());
        ResponseEntity<String> response = restTemplate.exchange(url, HttpMethod.GET, new HttpEntity<>(headers), String.class);
        if (!response.getStatusCode().is2xxSuccessful() || response.getBody() == null) {
            throw new IllegalStateException("Facility bookings list returned " + response.getStatusCode());
        }
        try {
            Object parsed = objectMapper.readValue(response.getBody(), Object.class);
            if (parsed instanceof java.util.List<?> list) {
                return (java.util.List<Map<String, Object>>) list;
            }
            if (parsed instanceof Map<?, ?> map && map.get("content") instanceof java.util.List<?> content) {
                return (java.util.List<Map<String, Object>>) content;
            }
            return java.util.List.of();
        } catch (Exception e) {
            throw new IllegalStateException("Facility bookings list response was not readable", e);
        }
    }
}
