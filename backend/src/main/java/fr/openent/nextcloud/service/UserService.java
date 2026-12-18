package fr.openent.nextcloud.service;

import fr.openent.nextcloud.config.NextcloudConfig;
import fr.openent.nextcloud.model.UserNextcloud;
import io.vertx.core.Future;
import io.vertx.core.json.JsonObject;

public interface UserService {

    /**
     * add and/or provide new user nextcloud and its session
     *
     * @param provider Nextcloud provider
     * @param   userBody        User Body request {@link UserNextcloud.RequestBody}
     * @return  Future Instance of User creation response {@link JsonObject}
     */
    Future<JsonObject> provideUserSession(final NextcloudConfig provider, UserNextcloud.RequestBody userBody);

    /**
     * change user info password
     *
     * @param provider Nextcloud provider
     * @param   userBody  User Body request {@link UserNextcloud.RequestBody}
     * @return  Future Instance of User edit info response {@link JsonObject}
     */
    Future<JsonObject> changeUserPassword(final NextcloudConfig provider, UserNextcloud.RequestBody userBody);

    /**
     * Get User Nextcloud info
     *
     * @param provider Nextcloud provider
     * @param   userId  User identifier (login ENT)
     * @return  Future Instance of User from Nextcloud {@link UserNextcloud}
     */
    Future<UserNextcloud> getUserInfo(NextcloudConfig provider, String userId);

    /**
     * Get User Session Token Provider
     *
     * @param provider      Nextcloud provider
     * @param   userId  User identifier (ENT part)
     * @return  Future Instance of User Session Token Provider from Nextcloud {@link UserNextcloud.TokenProvider}
     */
    Future<UserNextcloud.TokenProvider> getUserSession(NextcloudConfig provider, String userId);

    /**
     * Get a usable User Session: one with an app password or a valid OAuth2 access token.
     *
     * @param provider  Nextcloud provider
     * @param userId    User identifier (ENT part)
     * @return  Future of the session, failed with {@link fr.openent.nextcloud.core.exceptions.SessionMissingException}
     *          when the user has no usable session on this provider
     */
    Future<UserNextcloud.TokenProvider> getRequiredUserSession(NextcloudConfig provider, String userId);

    /**
     * Unlink the user's OAuth2 account: remove the OAuth2 tokens stored for this provider. The app password of a
     * provisioned account, if any, is kept.
     *
     * @param provider  Nextcloud provider
     * @param userId    User identifier (ENT part)
     * @return  Future completed once unlinked
     */
    Future<Void> unlinkOauthAccount(NextcloudConfig provider, String userId);

    /**
     * Exchange an OAuth2 authorization code for an access/refresh token pair.
     *
     * @param provider Nextcloud provider
     * @param code  authorization code returned by Nextcloud's OAuth2 consent page
     * @return  Future Instance of the exchanged OAuth2 token {@link UserNextcloud.OAuthToken}
     */
    Future<UserNextcloud.OAuthToken> exchangeAuthorizationCode(NextcloudConfig provider, String code);

    /**
     * Persist an OAuth2 token pair for the given ENT user.
     *
     * @param provider  Nextcloud provider
     * @param userId    User identifier (ENT part)
     * @param token     OAuth2 token to persist {@link UserNextcloud.OAuthToken}
     * @return  Future completed once persisted
     */
    Future<Void> persistOauthTokens(NextcloudConfig provider, String userId, UserNextcloud.OAuthToken token);

    /**
     * Check whether the given ENT user already has a NextCloud OAuth2 token stored.
     *
     * @param provider  Nextcloud provider
     * @param userId    User identifier (ENT part)
     * @return  Future of true if a token is stored, false otherwise
     */
    Future<Boolean> getOauthStatus(NextcloudConfig provider, String userId);
}
