package fr.openent.nextcloud.config;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Nextcloud providers configured for one ENT host, one of them being the default provider.
 */
public class NextcloudHostProviders {
    private final String defaultProviderId;
    private final Map<String, NextcloudConfig> providersById;

    /**
     * @param defaultProviderId identifier of the default provider, must be one of the providers
     * @param providers         providers of the host, in configuration order
     * @throws IllegalArgumentException if there is no provider or if the default provider is not one of them
     */
    public NextcloudHostProviders(String defaultProviderId, List<NextcloudConfig> providers) {
        final Map<String, NextcloudConfig> byId = new LinkedHashMap<>();
        for (NextcloudConfig provider : providers) {
            byId.put(provider.id(), provider);
        }
        if (byId.isEmpty()) {
            throw new IllegalArgumentException("no Nextcloud provider configured");
        }
        if (!byId.containsKey(defaultProviderId)) {
            throw new IllegalArgumentException("default Nextcloud provider '" + defaultProviderId
                    + "' is not one of the configured providers " + byId.keySet());
        }
        this.defaultProviderId = defaultProviderId;
        this.providersById = Collections.unmodifiableMap(byId);
    }

    public String defaultProviderId() {
        return this.defaultProviderId;
    }

    public NextcloudConfig defaultProvider() {
        return this.providersById.get(this.defaultProviderId);
    }

    /**
     * @param providerId provider identifier
     * @return the provider, or empty if this host has no provider with this identifier
     */
    public Optional<NextcloudConfig> get(String providerId) {
        return Optional.ofNullable(this.providersById.get(providerId));
    }

    /**
     * @return the providers of the host, in configuration order
     */
    public List<NextcloudConfig> list() {
        return Collections.unmodifiableList(new ArrayList<>(this.providersById.values()));
    }
}
