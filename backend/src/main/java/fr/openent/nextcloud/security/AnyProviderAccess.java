package fr.openent.nextcloud.security;

import fr.openent.nextcloud.config.NextcloudHostProviders;
import fr.openent.nextcloud.config.NextcloudProviderRegistry;
import fr.wseduc.webutils.http.Binding;
import fr.wseduc.webutils.http.Renders;
import io.vertx.core.Handler;
import io.vertx.core.http.HttpServerRequest;
import org.entcore.common.http.filter.ResourcesProvider;
import org.entcore.common.user.UserInfos;

/**
 * Grants a request to the user who holds the workflow right of at least one provider of the request host.
 * An unknown host is let through: the controller then renders its 404.
 */
public class AnyProviderAccess implements ResourcesProvider {
    private final NextcloudProviderRegistry registry;

    /**
     * Used by the framework: relies on the registry given to {@link ProviderAccess#init(NextcloudProviderRegistry)}.
     */
    public AnyProviderAccess() {
        this(null);
    }

    AnyProviderAccess(NextcloudProviderRegistry registry) {
        this.registry = registry;
    }

    @Override
    public void authorize(HttpServerRequest request, Binding binding, UserInfos user, Handler<Boolean> handler) {
        if (user == null) {
            handler.handle(false);
            return;
        }
        final NextcloudHostProviders hostProviders = ProviderAccess.registry(this.registry)
                .providers(Renders.getHost(request)).orElse(null);
        handler.handle(hostProviders == null
                || hostProviders.list().stream().anyMatch(provider -> ProviderAccess.hasRight(user, provider)));
    }
}
