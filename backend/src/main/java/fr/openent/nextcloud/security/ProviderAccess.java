package fr.openent.nextcloud.security;

import fr.openent.nextcloud.config.NextcloudConfig;
import fr.openent.nextcloud.config.NextcloudProviderRegistry;
import fr.openent.nextcloud.core.constants.Field;
import fr.openent.nextcloud.helper.WorkflowHelper;
import fr.wseduc.webutils.http.Binding;
import fr.wseduc.webutils.http.Renders;
import io.vertx.core.Handler;
import io.vertx.core.http.HttpServerRequest;
import org.entcore.common.http.filter.ResourcesProvider;
import org.entcore.common.user.UserInfos;

/**
 * Grants a request to the user who holds the workflow right of the targeted provider ({@code provider} query parameter,
 * or the host's default provider): the Nextcloud right or the Nuage right, as the provider's {@code right} configures it.
 * When the route has a {@code :userid} parameter, it must also be the connected user.
 * An unknown provider is let through: the controller then renders its 404.
 */
public class ProviderAccess implements ResourcesProvider {
    private static volatile NextcloudProviderRegistry sharedRegistry;

    private final NextcloudProviderRegistry registry;

    /**
     * Used by the framework: relies on the registry given to {@link #init(NextcloudProviderRegistry)} at module start.
     */
    public ProviderAccess() {
        this(null);
    }

    ProviderAccess(NextcloudProviderRegistry registry) {
        this.registry = registry;
    }

    /**
     * Give the providers registry to the filters instantiated by the framework. Call it before adding the controllers.
     *
     * @param registry Nextcloud providers registry
     */
    public static void init(NextcloudProviderRegistry registry) {
        sharedRegistry = registry;
    }

    static NextcloudProviderRegistry registry(NextcloudProviderRegistry registry) {
        final NextcloudProviderRegistry resolved = registry != null ? registry : sharedRegistry;
        if (resolved == null) {
            throw new IllegalStateException("ProviderAccess.init must be called before any request");
        }
        return resolved;
    }

    /**
     * @param user     connected user
     * @param provider Nextcloud provider
     * @return true if the user holds the workflow right the provider requires
     */
    public static boolean hasRight(UserInfos user, NextcloudConfig provider) {
        return user != null && provider != null && WorkflowHelper.hasRight(user, provider.right());
    }

    @Override
    public void authorize(HttpServerRequest request, Binding binding, UserInfos user, Handler<Boolean> handler) {
        if (user == null) {
            handler.handle(false);
            return;
        }
        final String userId = request.getParam(Field.USERID);
        if (userId != null && !userId.equals(user.getUserId())) {
            handler.handle(false);
            return;
        }
        handler.handle(registry(this.registry).resolve(Renders.getHost(request), request.getParam(Field.PROVIDER))
                .map(provider -> hasRight(user, provider))
                .orElse(true));
    }
}
