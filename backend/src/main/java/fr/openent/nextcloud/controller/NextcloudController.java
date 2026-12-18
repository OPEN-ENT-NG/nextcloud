package fr.openent.nextcloud.controller;

import fr.openent.nextcloud.config.NextcloudConfig;
import fr.openent.nextcloud.config.NextcloudHostProviders;
import fr.openent.nextcloud.config.NextcloudProviderRegistry;
import fr.openent.nextcloud.core.constants.Field;
import fr.openent.nextcloud.core.constants.WorkflowRight;
import fr.openent.nextcloud.helper.ProviderRequestHelper;
import fr.openent.nextcloud.security.AnyProviderAccess;
import fr.openent.nextcloud.security.ProviderAccess;
import fr.openent.nextcloud.service.ServiceFactory;
import fr.wseduc.rs.ApiDoc;
import fr.wseduc.rs.Get;
import fr.wseduc.security.ActionType;
import fr.wseduc.security.SecuredAction;
import fr.wseduc.webutils.http.Renders;
import io.vertx.core.http.HttpServerRequest;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import org.entcore.common.controller.ControllerHelper;
import org.entcore.common.events.EventStore;
import org.entcore.common.events.EventStoreFactory;
import org.entcore.common.http.filter.ResourceFilter;
import org.entcore.common.user.UserUtils;


public class NextcloudController extends ControllerHelper {

    private final EventStore eventStore;
    private final NextcloudProviderRegistry providerRegistry;

    public NextcloudController(ServiceFactory serviceFactory) {
        this.eventStore = EventStoreFactory.getFactory().getEventStore(fr.openent.nextcloud.Nextcloud.class.getSimpleName());
        this.providerRegistry = serviceFactory.providerRegistry();
    }

    @Get("")
    @ApiDoc("Render view")
    @SecuredAction(WorkflowRight.VIEW)
    public void view(HttpServerRequest request) {
        Renders.notFound(request);
    }

    @Get("/nuage")
    @ApiDoc("Declare the Nuage workflow right, required by the providers configured with \"right\": \"nuage\"")
    @SecuredAction(WorkflowRight.NUAGE)
    public void nuage(HttpServerRequest request) {
        Renders.notFound(request);
    }

    @Get("/config/url")
    @ApiDoc("Fetch Nextcloud url")
    @SecuredAction(value = "", type = ActionType.RESOURCE)
    @ResourceFilter(ProviderAccess.class)
    public void getNextcloudUrl(HttpServerRequest request) {
        final NextcloudConfig provider = ProviderRequestHelper.resolveOrNotFound(providerRegistry, request);
        if (provider == null) return;
        Renders.renderJson(request, new JsonObject().put(Field.URL, provider.host()));
    }

    @Get("/config/isNextcloudUrlHidden")
    @ApiDoc("Fetch Nextcloud url hidden status")
    @SecuredAction(value = "", type = ActionType.RESOURCE)
    @ResourceFilter(ProviderAccess.class)
    public void getIsNextcloudUrlHidden(HttpServerRequest request) {
        final NextcloudConfig provider = ProviderRequestHelper.resolveOrNotFound(providerRegistry, request);
        if (provider == null) return;
        Renders.renderJson(request, new JsonObject().put(Field.CAMEL_IS_NEXTCLOUD_URL_HIDDEN, provider.isNextcloudUrlHidden()));
    }

    @Get("/config/providers")
    @ApiDoc("List the Nextcloud providers of the request host the user holds the right of")
    @SecuredAction(value = "", type = ActionType.RESOURCE)
    @ResourceFilter(AnyProviderAccess.class)
    public void getProviders(HttpServerRequest request) {
        final NextcloudHostProviders hostProviders = providerRegistry.providers(Renders.getHost(request)).orElse(null);
        if (hostProviders == null) {
            Renders.renderJson(request, new JsonObject().put(Field.ERROR, ProviderRequestHelper.PROVIDER_UNKNOWN), 404);
            return;
        }
        UserUtils.getUserInfos(eb, request, user -> {
            final JsonArray providers = new JsonArray();
            for (NextcloudConfig provider : hostProviders.list()) {
                if (!ProviderAccess.hasRight(user, provider)) continue;
                providers.add(new JsonObject()
                        .put(Field.ID, provider.id())
                        .put(Field.LABEL, provider.label())
                        .put(Field.CAMEL_IS_DEFAULT, provider.id().equals(hostProviders.defaultProviderId()))
                        .put(Field.CAMEL_SUPPORTS_PASSWORD, provider.supportsPassword())
                        .put(Field.CAMEL_SUPPORTS_OAUTH, provider.supportsOAuth()));
            }
            Renders.renderJson(request, new JsonObject().put(Field.DATA, providers));
        });
    }
}
