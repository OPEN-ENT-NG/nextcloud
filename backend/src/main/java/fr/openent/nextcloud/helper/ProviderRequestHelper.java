package fr.openent.nextcloud.helper;

import fr.openent.nextcloud.config.NextcloudConfig;
import fr.openent.nextcloud.config.NextcloudProviderRegistry;
import fr.openent.nextcloud.core.constants.Field;
import fr.wseduc.webutils.http.Renders;
import io.vertx.core.http.HttpServerRequest;
import io.vertx.core.json.JsonObject;

public class ProviderRequestHelper {
    public static final String PROVIDER_UNKNOWN = "nextcloud.provider.unknown";

    private ProviderRequestHelper() { throw new IllegalStateException("Helper ProviderRequest class"); }

    /**
     * Resolve the Nextcloud provider targeted by a request: the {@code provider} query parameter, or the default
     * provider of the request host when absent. A provider of another host is never resolved.
     * When no provider matches, a 404 is rendered and null is returned: the caller must then stop.
     *
     * @param registry Nextcloud providers registry
     * @param request  HTTP request
     * @return the provider, or null if a 404 has been rendered
     */
    public static NextcloudConfig resolveOrNotFound(NextcloudProviderRegistry registry, HttpServerRequest request) {
        final NextcloudConfig provider = registry.resolve(Renders.getHost(request), request.getParam(Field.PROVIDER)).orElse(null);
        if (provider == null) {
            Renders.renderJson(request, new JsonObject().put(Field.ERROR, PROVIDER_UNKNOWN), 404);
        }
        return provider;
    }
}
