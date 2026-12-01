package com.adwiiseagent.batch.service;

import com.adwiiseagent.batch.domain.PaymentProviderConfig;
import com.adwiiseagent.batch.repository.PaymentProviderConfigRepository;
import com.stripe.exception.StripeException;
import com.stripe.model.Subscription;
import com.stripe.net.RequestOptions;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.Optional;

/**
 * Service for interacting with Stripe API.
 * Handles subscription retrieval and sync operations.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class StripeService {

    private final PaymentProviderConfigRepository paymentProviderConfigRepository;
    private final EncryptionService encryptionService;
    // Plain SQL instead of entities, so ddl-auto=update never creates these service-owned tables or columns.
    private final JdbcTemplate jdbcTemplate;

    @Value("${stripe.platform.secret-key:}")
    private String platformSecretKey;

    /**
     * Retrieve a subscription from Stripe.
     *
     * @param tenantId The tenant ID
     * @param stripeSubscriptionId The Stripe subscription ID
     * @return Stripe Subscription object
     * @throws StripeException if there's an error fetching from Stripe
     * @throws IllegalArgumentException if Stripe API key is not found for the tenant
     */
    public Subscription retrieveSubscription(String tenantId, String stripeSubscriptionId) throws StripeException {
        return retrieveSubscription(tenantId, stripeAccountMode(tenantId, stripeSubscriptionId), stripeSubscriptionId);
    }

    /** Account the membership subscription lives in (membership_subscription.stripe_account_mode); PLATFORM if unknown. */
    private String stripeAccountMode(String tenantId, String stripeSubscriptionId) {
        try {
            return jdbcTemplate
                .query(
                    "SELECT stripe_account_mode FROM public.membership_subscription WHERE tenant_id = ? AND stripe_subscription_id = ?",
                    (rs, i) -> rs.getString(1),
                    tenantId,
                    stripeSubscriptionId
                )
                .stream()
                .filter(m -> m != null && !m.isBlank())
                .findFirst()
                .orElse("PLATFORM");
        } catch (DataAccessException e) {
            log.debug("stripe_account_mode not readable ({}); using PLATFORM", e.getMessage());
            return "PLATFORM";
        }
    }

    /**
     * Retrieve a subscription from the Stripe account it lives in.
     *
     * @param stripeAccountMode PLATFORM (platform key, or the tenant's payment_provider_config key when no
     *                          platform key is set) or TENANT (the tenant's own membership_stripe_account)
     */
    public Subscription retrieveSubscription(String tenantId, String stripeAccountMode, String stripeSubscriptionId)
        throws StripeException {
        boolean tenantAccount = "TENANT".equalsIgnoreCase(stripeAccountMode);
        String apiKey = tenantAccount ? getTenantMembershipApiKey(tenantId) : getPlatformApiKey(tenantId);
        if (apiKey == null || apiKey.isEmpty()) {
            throw new IllegalArgumentException(
                "Stripe API key not found for tenant " + tenantId + " (" + (tenantAccount ? "TENANT" : "PLATFORM") + " account)"
            );
        }

        log.debug("Retrieving Stripe subscription {} for tenant {}", stripeSubscriptionId, tenantId);

        try {
            // Key per request: the global Stripe.apiKey would mix tenants' accounts.
            Subscription subscription = Subscription.retrieve(
                stripeSubscriptionId,
                RequestOptions.builder().setApiKey(apiKey).build()
            );
            log.debug("Successfully retrieved Stripe subscription {} for tenant {}", stripeSubscriptionId, tenantId);
            return subscription;
        } catch (StripeException e) {
            log.error("Error retrieving Stripe subscription {} for tenant {}: {}",
                stripeSubscriptionId, tenantId, e.getMessage());
            throw e;
        }
    }

    private String getPlatformApiKey(String tenantId) {
        if (platformSecretKey != null && !platformSecretKey.isBlank()) {
            return platformSecretKey;
        }
        return getStripeApiKey(tenantId);
    }

    private String getTenantMembershipApiKey(String tenantId) {
        java.util.List<String> keys;
        try {
            keys = jdbcTemplate.query(
                "SELECT secret_key_encrypted FROM public.membership_stripe_account WHERE tenant_id = ?",
                (rs, i) -> rs.getString(1),
                tenantId
            );
        } catch (DataAccessException e) {
            log.error("Could not read membership Stripe account for tenant {}: {}", tenantId, e.getMessage());
            return null;
        }
        return keys
            .stream()
            .filter(k -> k != null && !k.isBlank())
            .findFirst()
            .map(k -> {
                try {
                    return encryptionService.decrypt(k);
                } catch (Exception e) {
                    log.error("Failed to decrypt membership Stripe key for tenant {}: {}", tenantId, e.getMessage());
                    return null;
                }
            })
            .orElse(null);
    }

    /**
     * Get Stripe API secret key from PaymentProviderConfig for a tenant.
     * Decrypts the encrypted secret key using the encryption service.
     *
     * @param tenantId The tenant ID
     * @return Stripe API secret key (decrypted), or null if not found
     */
    private String getStripeApiKey(String tenantId) {
        try {
            Optional<PaymentProviderConfig> configOpt = paymentProviderConfigRepository
                .findByTenantIdAndProvider(tenantId, "STRIPE");

            if (configOpt.isEmpty()) {
                log.warn("No Stripe configuration found for tenant: {}", tenantId);
                return null;
            }

            PaymentProviderConfig config = configOpt.get();

            // First try to get from encrypted field
            if (config.getProviderSecretKeyEncrypted() != null && !config.getProviderSecretKeyEncrypted().isEmpty()) {
                try {
                    String decryptedKey = encryptionService.decrypt(config.getProviderSecretKeyEncrypted());
                    log.debug("Successfully decrypted Stripe API key for tenant: {}", tenantId);
                    return decryptedKey;
                } catch (Exception e) {
                    log.error("Failed to decrypt Stripe API key for tenant {}: {}", tenantId, e.getMessage(), e);
                    return null;
                }
            }


            log.warn("Stripe secret key not found in configuration for tenant: {}", tenantId);
            return null;
        } catch (Exception e) {
            log.error("Error retrieving Stripe API key for tenant {}: {}", tenantId, e.getMessage(), e);
            return null;
        }
    }
}
