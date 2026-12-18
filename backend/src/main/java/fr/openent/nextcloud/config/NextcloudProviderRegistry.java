package fr.openent.nextcloud.config;

import fr.openent.nextcloud.core.constants.Field;
import fr.openent.nextcloud.core.constants.WorkflowRight;
import io.vertx.core.json.JsonObject;
import io.vertx.core.logging.Logger;
import io.vertx.core.logging.LoggerFactory;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Nextcloud providers of every ENT host.
 *
 * <p>Three configuration formats are accepted:</p>
 * <ol>
 *     <li>flat (no {@code nextcloud-providers} key): the module configuration is the provider of the module's {@code host};</li>
 *     <li>per host: {@code "nextcloud-providers": { "<host>": { "nextcloud-host": ..., ... } }};</li>
 *     <li>multi-provider: {@code "nextcloud-providers": { "<host>": { "default": "<id>", "providers": { "<id>": { ... } } } }}.</li>
 * </ol>
 * <p>The first two formats produce a single provider identified by {@link #DEFAULT_PROVIDER_ID}.</p>
 */
public class NextcloudProviderRegistry {
    /**
     * Identifier of the historical provider of each host. Existing user sessions are attached to it.
     */
    public static final String DEFAULT_PROVIDER_ID = "default";

    /**
     * Workflow rights a provider may require: the Nextcloud right, or the Nuage right.
     */
    public static final List<String> PROVIDER_RIGHTS = Collections.unmodifiableList(Arrays.asList(WorkflowRight.VIEW, WorkflowRight.NUAGE));

    private static final Logger log = LoggerFactory.getLogger(NextcloudProviderRegistry.class);

    private final Map<String, NextcloudHostProviders> providersByHost;

    public NextcloudProviderRegistry(Map<String, NextcloudHostProviders> providersByHost) {
        this.providersByHost = Collections.unmodifiableMap(new HashMap<>(providersByHost));
    }

    /**
     * Build the registry from the module configuration.
     *
     * @param config module configuration
     * @return the registry
     * @throws IllegalArgumentException if the configuration is invalid
     */
    public static NextcloudProviderRegistry fromConfig(JsonObject config) {
        final Map<String, NextcloudHostProviders> providersByHost = new HashMap<>();
        if (config.containsKey(Field.NEXTCLOUD_PROVIDERS)) {
            final JsonObject providersConfig = config.getJsonObject(Field.NEXTCLOUD_PROVIDERS, new JsonObject());
            if (providersConfig.isEmpty()) {
                log.warn("[Nextcloud@NextcloudProviderRegistry::fromConfig] no host configured in " + Field.NEXTCLOUD_PROVIDERS);
            }
            for (String host : providersConfig.fieldNames()) {
                providersByHost.put(host, parseHost(host, getObject(providersConfig, host, host)));
            }
        } else {
            final String moduleHost = config.getString(Field.HOST);
            if (moduleHost == null || !moduleHost.contains("//")) {
                throw new IllegalArgumentException("invalid Nextcloud configuration: no '" + Field.NEXTCLOUD_PROVIDERS
                        + "' and no valid module '" + Field.HOST + "'");
            }
            final String host = moduleHost.split("//")[1];
            providersByHost.put(host, single(host, config));
        }
        return new NextcloudProviderRegistry(providersByHost);
    }

    private static NextcloudHostProviders parseHost(String host, JsonObject hostConfig) {
        if (!hostConfig.containsKey(Field.PROVIDERS)) {
            return single(host, hostConfig);
        }
        final JsonObject providersConfig = getObject(hostConfig, Field.PROVIDERS, host);
        final List<NextcloudConfig> providers = new ArrayList<>();
        for (String providerId : providersConfig.fieldNames()) {
            providers.add(provider(host, providerId, getObject(providersConfig, providerId, host)));
        }
        final String defaultProviderId = hostConfig.getString(Field.DEFAULT, DEFAULT_PROVIDER_ID);
        try {
            return new NextcloudHostProviders(defaultProviderId, providers);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("invalid Nextcloud configuration for host '" + host + "': " + e.getMessage(), e);
        }
    }

    private static NextcloudHostProviders single(String host, JsonObject providerConfig) {
        return new NextcloudHostProviders(DEFAULT_PROVIDER_ID,
                Collections.singletonList(provider(host, DEFAULT_PROVIDER_ID, providerConfig)));
    }

    private static NextcloudConfig provider(String host, String providerId, JsonObject providerConfig) {
        final NextcloudConfig provider = new NextcloudConfig(providerId, providerConfig);
        final String context = "[Nextcloud@NextcloudProviderRegistry::fromConfig] provider '" + providerId + "' of host '" + host + "'";
        if (!PROVIDER_RIGHTS.contains(provider.right())) {
            throw new IllegalArgumentException("invalid Nextcloud configuration for host '" + host + "': provider '" + providerId
                    + "' has an unknown " + Field.RIGHT + " '" + provider.right() + "' (expected one of " + PROVIDER_RIGHTS + ")");
        }
        if (provider.host() == null) {
            log.warn(context + " has no " + Field.NEXTCLOUDHOST);
        }
        if (!provider.supportsPassword() && !provider.supportsOAuth()) {
            log.warn(context + " has neither " + Field.ADMINCREDENTIAL + " nor " + Field.OAUTH_CLIENT + " configured");
        }
        if (provider.supportsOAuth() && (provider.oauthClientSecret() == null || provider.oauthRedirectUri() == null)) {
            log.warn(context + " has an incomplete " + Field.OAUTH_CLIENT + " (client-secret or oauth-redirect-uri missing)");
        }
        return provider;
    }

    private static JsonObject getObject(JsonObject parent, String key, String host) {
        try {
            final JsonObject value = parent.getJsonObject(key);
            if (value == null) {
                throw new IllegalArgumentException("invalid Nextcloud configuration for host '" + host + "': '" + key + "' is empty");
            }
            return value;
        } catch (ClassCastException e) {
            throw new IllegalArgumentException("invalid Nextcloud configuration for host '" + host + "': '" + key
                    + "' must be an object", e);
        }
    }

    /**
     * @param host ENT host
     * @return the providers of the host, or empty if the host is not configured
     */
    public Optional<NextcloudHostProviders> providers(String host) {
        return Optional.ofNullable(this.providersByHost.get(host));
    }

    /**
     * Resolve the provider to use for a request.
     *
     * @param host       ENT host of the request
     * @param providerId requested provider, null or blank for the host's default provider
     * @return the provider, or empty if the host is not configured or has no such provider
     */
    public Optional<NextcloudConfig> resolve(String host, String providerId) {
        return providers(host).flatMap(hostProviders -> providerId == null || providerId.trim().isEmpty()
                ? Optional.of(hostProviders.defaultProvider())
                : hostProviders.get(providerId));
    }

    /**
     * @param host ENT host
     * @return the default provider of the host, or null if the host is not configured
     */
    public NextcloudConfig defaultProvider(String host) {
        return resolve(host, null).orElse(null);
    }
}
