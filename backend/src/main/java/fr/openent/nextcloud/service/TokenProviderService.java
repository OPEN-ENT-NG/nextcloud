package fr.openent.nextcloud.service;

import fr.openent.nextcloud.config.NextcloudConfig;
import fr.openent.nextcloud.model.UserNextcloud;
import io.vertx.core.Future;
import io.vertx.core.json.JsonObject;

public interface TokenProviderService {

    /**
     * add new user session to nextcloud
     *
     * @param provider Nextcloud provider
     * @param   userBody    User Body request {@link UserNextcloud.RequestBody}
     * @return  Future Instance of User creation response {@link JsonObject}
     */
    Future<JsonObject> provideNextcloudSession(final NextcloudConfig provider, UserNextcloud.RequestBody userBody);
}
