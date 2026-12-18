package fr.openent.nextcloud.helper;

import fr.openent.nextcloud.config.NextcloudConfig;
import fr.openent.nextcloud.config.NextcloudProviderRegistry;
import io.vertx.core.http.HttpServerRequest;
import io.vertx.core.json.JsonObject;
import io.vertx.core.logging.Logger;
import io.vertx.core.logging.LoggerFactory;
import org.entcore.common.events.EventHelper;
import org.entcore.common.events.EventStore;

/**
 * ACCESS and CREATE events tagged with the Nextcloud provider, so that the usage of each provider (e.g. Nuage) can be
 * measured separately.
 *
 * <p>The provider goes in the event's {@code module}, through the {@code override-module} attribute that every event
 * store supports: the PostgreSQL store writes known events into tables with fixed columns, where any other attribute
 * would make the insertion fail. The historical provider ({@link NextcloudProviderRegistry#DEFAULT_PROVIDER_ID}) keeps
 * the module's own name, so existing statistics are unchanged; another provider gets {@code <module>-<providerId>},
 * e.g. {@code Nextcloud-nc-nuage}.</p>
 */
public class ProviderEventHelper {
    private static final Logger log = LoggerFactory.getLogger(ProviderEventHelper.class);
    private static final String OVERRIDE_MODULE = "override-module";
    private static final String RESOURCE_TYPE = "resource-type";
    private static final String X_APP = "xApp";
    private static final String MOBILE = "mobile";

    private final EventHelper eventHelper;
    private final EventStore eventStore;
    private final String module;

    /**
     * @param eventStore event store of the module
     * @param module     name of the module in events, as given to the event store factory
     */
    public ProviderEventHelper(EventStore eventStore, String module) {
        this.eventHelper = new EventHelper(eventStore);
        this.eventStore = eventStore;
        this.module = module;
    }

    /**
     * @param provider Nextcloud provider
     * @return the module name of the provider's events, or null for the historical provider (module's own name)
     */
    public String moduleOf(NextcloudConfig provider) {
        return NextcloudProviderRegistry.DEFAULT_PROVIDER_ID.equals(provider.id()) ? null : this.module + "-" + provider.id();
    }

    public void onAccess(HttpServerRequest request, NextcloudConfig provider) {
        final String providerModule = moduleOf(provider);
        if (providerModule == null) {
            this.eventHelper.onAccess(request);
            return;
        }
        // same rule as EventHelper.onAccess: no ACCESS event for the mobile webview
        if (MOBILE.equals(request.getParam(X_APP))) {
            return;
        }
        try {
            this.eventStore.createAndStoreEvent(EventHelper.ACCESS_EVENT, request,
                    new JsonObject().put(OVERRIDE_MODULE, providerModule));
        } catch (Exception e) {
            log.error("ACCESS event failed", e);
        }
    }

    public void onCreateResource(HttpServerRequest request, String resourceType, NextcloudConfig provider) {
        final String providerModule = moduleOf(provider);
        if (providerModule == null) {
            this.eventHelper.onCreateResource(request, resourceType);
            return;
        }
        try {
            this.eventStore.createAndStoreEvent(EventHelper.CREATE_EVENT, request, new JsonObject()
                    .put(RESOURCE_TYPE, resourceType)
                    .put(OVERRIDE_MODULE, providerModule));
        } catch (Exception e) {
            log.error("CREATE event failed", e);
        }
    }
}
