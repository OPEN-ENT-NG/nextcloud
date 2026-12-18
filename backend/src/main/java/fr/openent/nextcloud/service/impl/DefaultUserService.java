package fr.openent.nextcloud.service.impl;

import fr.openent.nextcloud.Nextcloud;
import fr.openent.nextcloud.config.NextcloudConfig;
import fr.openent.nextcloud.core.constants.Field;
import fr.openent.nextcloud.core.exceptions.OAuthTokenRejectedException;
import fr.openent.nextcloud.core.exceptions.SessionMissingException;
import fr.openent.nextcloud.core.enums.EditableDataField;
import fr.openent.nextcloud.helper.HttpResponseHelper;
import fr.openent.nextcloud.helper.PromiseHelper;
import fr.openent.nextcloud.model.OCSResponse;
import fr.openent.nextcloud.model.UserNextcloud;
import fr.openent.nextcloud.service.DocumentsService;
import fr.openent.nextcloud.service.ServiceFactory;
import fr.openent.nextcloud.service.TokenProviderService;
import fr.openent.nextcloud.service.UserService;
import io.vertx.core.AsyncResult;
import io.vertx.core.Future;
import io.vertx.core.MultiMap;
import io.vertx.core.Promise;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import io.vertx.core.logging.Logger;
import io.vertx.core.logging.LoggerFactory;
import io.vertx.core.buffer.Buffer;
import io.vertx.ext.web.client.HttpRequest;
import io.vertx.ext.web.client.HttpResponse;
import io.vertx.ext.web.client.WebClient;
import io.vertx.ext.web.codec.BodyCodec;
import org.apache.commons.text.RandomStringGenerator;
import org.entcore.common.sql.Sql;
import org.entcore.common.sql.SqlResult;

import java.nio.charset.StandardCharsets;

public class DefaultUserService implements UserService {
    private final Logger log = LoggerFactory.getLogger(DefaultUserService.class);
    private final WebClient client;
    private final TokenProviderService tokenProviderService;
    private final DocumentsService documentsService;

    private static final String USER_ENDPOINT = "/cloud/users";
    private static final String CURRENT_USER_ENDPOINT = "/cloud/user";
    private static final String OAUTH_TOKEN_ENDPOINT = "/apps/oauth2/api/v1/token";

    public DefaultUserService(ServiceFactory serviceFactory) {
        this.client = serviceFactory.webClient();
        this.tokenProviderService = serviceFactory.tokenProviderService();
        this.documentsService = serviceFactory.documentsService();
    }

    @Override
    public Future<JsonObject> provideUserSession(final NextcloudConfig provider, UserNextcloud.RequestBody userBody) {
        if (!provider.supportsPassword()) {
            // no technical account to provision users with: the user connects with OAuth2 instead
            return Future.succeededFuture(new JsonObject());
        }
        Promise<JsonObject> promise = Promise.promise();
        this.getUserInfo(provider, userBody.userId())
                .compose(userNextcloud -> resolveUserSession(provider, userBody, userNextcloud))
                .onSuccess(res -> promise.complete())
                .onFailure(promise::fail);
        return promise.future();
    }

    /**
     * This method will attempt to resolve user's session by providing its token
     * This will be proceeded in several steps :
     *  - With fetched user nextcloud info, we determine whether its id is existent and if its session (sql) is already created
     *  in that case we do nothing
     *  - However, if its missing session we create a new session by changing its password and creating a new token session
     *
     *  If none is existent, we create a new user and we provide its session
     *
     * @param provider Nextcloud provider
     * @param   userBody        User Body request {@link UserNextcloud.RequestBody}
     * @param   userNextcloud   user nextcloud info {@link UserNextcloud}
     * @return  Empty response (succeed will resolve user's session by persisting it via database)
     */
    private Future<Void> resolveUserSession(final NextcloudConfig provider, UserNextcloud.RequestBody userBody, UserNextcloud userNextcloud) {
        Promise<Void> promise = Promise.promise();
        if (userNextcloud.id() != null) {
            this.getUserSession(provider, userBody.userId())
                    .compose(userSession -> this.checkSessionValidity(provider, userSession))
                    .onSuccess(userSession -> {
                        if (userSession.isEmpty()) {
                            userBody.setPassword(generateUserPassword());
                            this.changeUserPassword(provider, userBody)
                                    .compose(res -> this.tokenProviderService.provideNextcloudSession(provider, userBody))
                                    .onSuccess(res -> promise.complete())
                                    .onFailure(promise::fail);
                        } else {
                            promise.complete();
                        }
                    })
                    .onFailure(promise::fail);
        } else {
            // case no exist, we create a user and its session token
            userBody.setPassword(generateUserPassword());
            this.addNewUser(provider, userBody)
                    .compose(res -> this.tokenProviderService.provideNextcloudSession(provider, userBody))
                    .onSuccess(res -> promise.complete())
                    .onFailure(promise::fail);
        }
        return promise.future();
    }

    /**
     * Check if the user's token is still up-to-date in the database
     * @param provider Nextcloud provider
     * @param userSession   User session
     * @return              Future with the updated session if update needed, else old session.
     */
    private Future<UserNextcloud.TokenProvider> checkSessionValidity(NextcloudConfig provider, UserNextcloud.TokenProvider userSession) {
        Promise<UserNextcloud.TokenProvider> promise = Promise.promise();
        if (userSession.isEmpty()) {
            promise.complete(new UserNextcloud.TokenProvider());
        } else {
            documentsService.parameterizedListFiles(provider, userSession, null, response -> {
                if (response.failed()) {
                    String messageToFormat = "[Nextcloud@%s::checkSessionValidity] Error during request for token validity check : %s";
                    PromiseHelper.reject(log, messageToFormat, this.getClass().getSimpleName(), response.cause(), promise);
                } else {
                    handleSessionCheckStatus(userSession, response, promise);
                }
            });
        }
        return promise.future();
    }

    /**
     * Complete the promise depending on the status code of the token check request.
     * @param userSession   User session.
     * @param response      Check token request (can be anything, just to check user access to his nc account).
     * @param promise       Promise to complete.
     */
    private void handleSessionCheckStatus(UserNextcloud.TokenProvider userSession, AsyncResult<HttpResponse<String>> response, Promise<UserNextcloud.TokenProvider> promise) {
        int statusCode = response.result().statusCode();
        if (statusCode == 401) {
            promise.complete(new UserNextcloud.TokenProvider());
        } else if (statusCode == 200 || statusCode == 207) {
            promise.complete(userSession);
        } else {
            String messageToFormat = "[Nextcloud@%s::handleSessionCheckStatus] Request responded error code : %s";
            PromiseHelper.reject(log, messageToFormat, this.getClass().getSimpleName(), response.cause(), promise);
        }
    }

    private Future<JsonObject> addNewUser(final NextcloudConfig provider, UserNextcloud.RequestBody userBody) {
        Promise<JsonObject> promise = Promise.promise();
        final NextcloudConfig nextcloudConfig = provider;
        this.client.postAbs(nextcloudConfig.host() + nextcloudConfig.ocsEndpoint() + USER_ENDPOINT)
                .basicAuthentication(nextcloudConfig.username(), nextcloudConfig.password())
                .putHeader(Field.OCS_API_REQUEST, String.valueOf(true))
                .addQueryParam(Field.FORMAT, Field.JSON)
                .as(BodyCodec.string(StandardCharsets.UTF_8.toString()))
                .sendJsonObject(userBody.toJSON(nextcloudConfig), responseAsync -> proceedUserCreation(nextcloudConfig, userBody, responseAsync, promise));
        return promise.future();
    }

    /**
     * Proceed async event after HTTP adding new user API endpoint has been sent
     *
     * @param   nextcloudConfig nextcloudConfig
     * @param   userBody        request user body sent {@link UserNextcloud.RequestBody}
     * @param   responseAsync   HttpResponse of string depending on its state {@link AsyncResult}
     * @param   promise         Promise that could be completed or fail sending {@link JsonObject}
     */
    private void proceedUserCreation(final NextcloudConfig nextcloudConfig, UserNextcloud.RequestBody userBody, AsyncResult<HttpResponse<String>> responseAsync,
                                     Promise<JsonObject> promise) {
        if (responseAsync.failed()) {
            String messageToFormat = "[Nextcloud@%s::proceedUserCreation] An error has occurred during fetching endpoint : %s";
            PromiseHelper.reject(log, messageToFormat, this.getClass().getSimpleName(), responseAsync, promise);
        } else {
            HttpResponse<String> response = responseAsync.result();
            if (response.statusCode() != 200) {
                String messageToFormat = "[Nextcloud@%s::proceedUserCreation] Response status is not a HTTP 200 : %s : %s";
                HttpResponseHelper.reject(log, messageToFormat, this.getClass().getSimpleName(), response, promise);
            } else {
                JsonObject result = new JsonObject()
                        .put(Field.STATUS, Field.OK)
                        .put(Field.DATA, userBody.toJSON(nextcloudConfig));
                promise.complete(result);
            }
        }
    }

    @Override
    public Future<UserNextcloud> getUserInfo(NextcloudConfig provider, String userId) {
        if (!provider.supportsPassword()) {
            // no admin account on this provider (e.g. Nuage): the user reads their own info with their own session
            return getRequiredUserSession(provider, userId).compose(session -> getCurrentUserInfo(provider, session));
        }
        Promise<UserNextcloud> promise = Promise.promise();
        final NextcloudConfig nextcloudConfig = provider;
        this.client.getAbs(nextcloudConfig.host() + nextcloudConfig.ocsEndpoint() + USER_ENDPOINT + "/" + userId)
                .basicAuthentication(nextcloudConfig.username(), nextcloudConfig.password())
                .putHeader(Field.OCS_API_REQUEST, String.valueOf(true))
                .as(BodyCodec.jsonObject())
                .addQueryParam(Field.FORMAT, Field.JSON)
                .send(responseAsync -> proceedUserInfo(responseAsync, promise));
        return promise.future();
    }

    /**
     * Get the info (quota included) of the user authenticated by the session, from OCS {@code /cloud/user}.
     *
     * @param provider  Nextcloud provider
     * @param session   User session (OAuth2 access token or app password)
     * @return  Future Instance of User from Nextcloud {@link UserNextcloud}
     */
    private Future<UserNextcloud> getCurrentUserInfo(NextcloudConfig provider, UserNextcloud.TokenProvider session) {
        Promise<UserNextcloud> promise = Promise.promise();
        HttpRequest<Buffer> request = this.client.getAbs(provider.host() + provider.ocsEndpoint() + CURRENT_USER_ENDPOINT);
        request = session.hasOAuthAccessToken()
                ? request.bearerTokenAuthentication(session.accessToken())
                : request.basicAuthentication(session.userId(), session.token());
        request.putHeader(Field.OCS_API_REQUEST, String.valueOf(true))
                .as(BodyCodec.jsonObject())
                .addQueryParam(Field.FORMAT, Field.JSON)
                .send(responseAsync -> proceedUserInfo(responseAsync, promise));
        return promise.future();
    }

    /**
     * Proceed async event after HTTP get user API endpoint has been sent
     *
     * @param   responseAsync   HttpResponse of string depending on its state {@link AsyncResult}
     * @param   promise         Promise that could be completed or fail sending {@link UserNextcloud}
     */
    private void proceedUserInfo(AsyncResult<HttpResponse<JsonObject>> responseAsync, Promise<UserNextcloud> promise) {
        if (responseAsync.failed()) {
            String messageToFormat = "[Nextcloud@%s::getUserInfo] An error has occurred during fetching endpoint : %s";
            PromiseHelper.reject(log, messageToFormat, this.getClass().getSimpleName(), responseAsync, promise);
        } else {
            HttpResponse<JsonObject> response = responseAsync.result();
            if (response.statusCode() != 200) {
                String messageToFormat = "[Nextcloud@%s::getUserInfo] Response status is not a HTTP 200 : %s : %s";
                HttpResponseHelper.reject(log, messageToFormat, this.getClass().getSimpleName(), response, promise);
            } else {
                OCSResponse ocsResponse = new OCSResponse(response.body().getJsonObject(Field.OCS, new JsonObject()));
                promise.complete(new UserNextcloud(ocsResponse.data()));
            }
        }
    }

    @Override
    public Future<UserNextcloud.TokenProvider> getUserSession(NextcloudConfig provider, String userId) {
        return loadUserSession(provider, userId, true);
    }

    @Override
    public Future<UserNextcloud.TokenProvider> getRequiredUserSession(NextcloudConfig provider, String userId) {
        return getUserSession(provider, userId).compose(session -> session.hasOAuthAccessToken() || session.token() != null
                ? Future.succeededFuture(session)
                : Future.failedFuture(new SessionMissingException(provider.id())));
    }

    /**
     * Load the user session of a provider, refreshing its OAuth2 access token when expired.
     * An expired access token that cannot be refreshed is left out of the session: the app password, if any, is then
     * used, otherwise the session is missing and the user has to link their account again.
     *
     * @param provider      Nextcloud provider
     * @param userId        User identifier (ENT part)
     * @param allowRefresh  false when reloading after a refused refresh, to never loop
     * @return  Future Instance of User Session Token Provider {@link UserNextcloud.TokenProvider}
     */
    private Future<UserNextcloud.TokenProvider> loadUserSession(NextcloudConfig provider, String userId, boolean allowRefresh) {
        Promise<UserNextcloud.TokenProvider> promise = Promise.promise();
        String query = "SELECT *, (token_expires_at IS NOT NULL AND token_expires_at <= now()) AS token_expired " +
                "FROM " + Nextcloud.DB_SCHEMA + ".user WHERE user_id = ? AND provider_id = ?";
        JsonArray param = new JsonArray().add(userId).add(provider.id());
        Sql.getInstance().prepared(query, param, SqlResult.validUniqueResultHandler(event -> {
            if (event.isLeft()) {
                String messageToFormat = "[Nextcloud@%s::getUserSession] An error has occurred during fetching user session : %s";
                PromiseHelper.reject(log, messageToFormat, this.getClass().getSimpleName(), event, promise);
                return;
            }
            JsonObject userSession = event.right().getValue();
            String refreshToken = userSession.getString(Field.REFRESH_TOKEN, null);
            boolean tokenExpired = userSession.getBoolean(Field.TOKEN_EXPIRED, false);
            UserNextcloud.TokenProvider tokenProvider = new UserNextcloud.TokenProvider()
                    .setUserId(userSession.getString(Field.USER_ID, null))
                    .setUserName(userSession.getString(Field.USERNAME, null))
                    .setToken(userSession.getString(Field.PASSWORD, null))
                    .setAccessToken(userSession.getString(Field.ACCESS_TOKEN, null))
                    .setOauthUserId(userSession.getString(Field.OAUTH_USER_ID, null));
            if (!tokenExpired || !tokenProvider.hasOAuthAccessToken()) {
                promise.complete(tokenProvider);
            } else if (refreshToken == null || !allowRefresh) {
                promise.complete(tokenProvider.setAccessToken(null));
            } else {
                refreshAccessToken(provider, refreshToken)
                        .compose(newToken -> persistOauthTokens(provider, userId, newToken).map(v -> newToken))
                        .onSuccess(newToken -> {
                            tokenProvider.setAccessToken(newToken.accessToken());
                            if (newToken.nextcloudUserId() != null) {
                                tokenProvider.setOauthUserId(newToken.nextcloudUserId());
                            }
                            promise.complete(tokenProvider);
                        })
                        .onFailure(err -> {
                            if (!(err instanceof OAuthTokenRejectedException)) {
                                // network or server error: keep the tokens, a later request may refresh them
                                promise.fail(err);
                                return;
                            }
                            // The refresh token is revoked, or a concurrent request has just used it (Nextcloud rotates
                            // refresh tokens): clear the tokens only if they are still the ones we used, then reload.
                            clearOauthTokens(provider, userId, refreshToken)
                                    .compose(v -> loadUserSession(provider, userId, false))
                                    .onComplete(promise);
                        });
            }
        }));
        return promise.future();
    }

    /**
     * Clear the OAuth2 tokens of a user session.
     *
     * @param provider              Nextcloud provider
     * @param userId                User identifier (ENT part)
     * @param expectedRefreshToken  clear only if the stored refresh token is still this one, null to clear anyway
     * @return  Future completed once cleared
     */
    private Future<Void> clearOauthTokens(NextcloudConfig provider, String userId, String expectedRefreshToken) {
        Promise<Void> promise = Promise.promise();
        String query = "UPDATE " + Nextcloud.DB_SCHEMA + ".user SET access_token = NULL, refresh_token = NULL, " +
                "token_expires_at = NULL, last_modified = now() WHERE user_id = ? AND provider_id = ?";
        JsonArray param = new JsonArray().add(userId).add(provider.id());
        if (expectedRefreshToken != null) {
            query += " AND refresh_token = ?";
            param.add(expectedRefreshToken);
        }
        Sql.getInstance().prepared(query, param, SqlResult.validRowsResultHandler(event -> {
            if (event.isLeft()) {
                String messageToFormat = "[Nextcloud@%s::clearOauthTokens] An error has occurred during tokens removal : %s";
                PromiseHelper.reject(log, messageToFormat, this.getClass().getSimpleName(), event, promise);
            } else {
                promise.complete();
            }
        }));
        return promise.future();
    }

    @Override
    public Future<Void> unlinkOauthAccount(NextcloudConfig provider, String userId) {
        return clearOauthTokens(provider, userId, null);
    }

    @Override
    public Future<JsonObject> changeUserPassword(final NextcloudConfig provider, UserNextcloud.RequestBody userBody) {
        Promise<JsonObject> promise = Promise.promise();
        this.editUserInfo(provider, userBody.userId(), EditableDataField.PASSWORD, userBody.password())
                .onSuccess(promise::complete)
                .onFailure(promise::fail);
        return promise.future();
    }

    /**
     * This method allows you to call it by any change of user's info
     *
     * @param provider Nextcloud provider
     * @param   userId              user nextcloud identifier (not the ENT user identifier)
     * @param   editableDataField   dataField option to wish to edit {@link EditableDataField} enum
     * @param   value               Value to pass to its data field
     * @return  OCS response
     */
    private Future<JsonObject> editUserInfo(NextcloudConfig provider, String userId, EditableDataField editableDataField, String value) {
        Promise<JsonObject> promise = Promise.promise();
        JsonObject payload = new JsonObject()
                .put(Field.KEY, editableDataField.dataField())
                .put(Field.VALUE, value);
        final NextcloudConfig nextcloudConfig = provider;
        this.client.putAbs(nextcloudConfig.host() + nextcloudConfig.ocsEndpoint() + USER_ENDPOINT + "/" + userId)
                .basicAuthentication(nextcloudConfig.username(), nextcloudConfig.password())
                .putHeader(Field.OCS_API_REQUEST, String.valueOf(true))
                .as(BodyCodec.jsonObject())
                .addQueryParam(Field.FORMAT, Field.JSON)
                .sendJsonObject(payload, responseAsync -> onEditUserInfoHandler(responseAsync, promise));
        return promise.future();
    }

    /**
     * Proceed async event after HTTP PUT on user info API endpoint has been sent
     *
     * @param   responseAsync   HttpResponse of Jsonobject {@link AsyncResult}
     * @param   promise         Promise that could be completed or fail sending {@link JsonObject}
     */
    private void onEditUserInfoHandler(AsyncResult<HttpResponse<JsonObject>> responseAsync, Promise<JsonObject> promise) {
        if (responseAsync.failed()) {
            String messageToFormat = "[Nextcloud@%s::onEditUserInfoHandler] An error has occurred during fetching endpoint : %s";
            PromiseHelper.reject(log, messageToFormat, this.getClass().getSimpleName(), responseAsync, promise);
        } else {
            HttpResponse<JsonObject> response = responseAsync.result();
            if (response.statusCode() != 200) {
                String messageToFormat = "[Nextcloud@%s::onEditUserInfoHandler] Response status is not a HTTP 200 : %s : %s";
                HttpResponseHelper.reject(log, messageToFormat, this.getClass().getSimpleName(), response, promise);
            } else {
                promise.complete(response.body());
            }
        }
    }

    @Override
    public Future<UserNextcloud.OAuthToken> exchangeAuthorizationCode(final NextcloudConfig provider, String code) {
        MultiMap form = MultiMap.caseInsensitiveMultiMap()
                .add(Field.GRANT_TYPE, Field.AUTHORIZATION_CODE)
                .add(Field.CODE, code)
                .add(Field.REDIRECT_URI, provider.oauthRedirectUri());
        return postTokenEndpoint(provider, form);
    }

    /**
     * Exchange a stored refresh token for a new access/refresh token pair.
     *
     * @param provider          Nextcloud provider
     * @param refreshToken  refresh token stored for the ENT user
     * @return  Future Instance of the refreshed OAuth2 token {@link UserNextcloud.OAuthToken}
     */
    private Future<UserNextcloud.OAuthToken> refreshAccessToken(final NextcloudConfig provider, String refreshToken) {
        MultiMap form = MultiMap.caseInsensitiveMultiMap()
                .add(Field.GRANT_TYPE, Field.REFRESH_TOKEN)
                .add(Field.REFRESH_TOKEN, refreshToken);
        return postTokenEndpoint(provider, form);
    }

    /**
     * POST the given form to Nextcloud's OAuth2 token endpoint (authorization_code and
     * refresh_token grants share this same endpoint and response shape).
     *
     * @param provider  Nextcloud provider
     * @param form  form body, expected to already carry grant_type and its related params
     * @return  Future Instance of the resulting OAuth2 token {@link UserNextcloud.OAuthToken}
     */
    private Future<UserNextcloud.OAuthToken> postTokenEndpoint(final NextcloudConfig provider, MultiMap form) {
        Promise<UserNextcloud.OAuthToken> promise = Promise.promise();
        final NextcloudConfig nextcloudConfig = provider;
        this.client.postAbs(stripTrailingSlash(nextcloudConfig.oauthHost()) + OAUTH_TOKEN_ENDPOINT)
                .basicAuthentication(nextcloudConfig.oauthClientId(), nextcloudConfig.oauthClientSecret())
                .as(BodyCodec.jsonObject())
                .sendForm(form, responseAsync -> proceedTokenExchange(responseAsync, promise));
        return promise.future();
    }

    /**
     * Proceed async event after HTTP POST on the OAuth2 token endpoint has been sent
     *
     * @param   responseAsync   HttpResponse of JsonObject {@link AsyncResult}
     * @param   promise         Promise that could be completed or fail sending {@link UserNextcloud.OAuthToken}
     */
    private void proceedTokenExchange(AsyncResult<HttpResponse<JsonObject>> responseAsync, Promise<UserNextcloud.OAuthToken> promise) {
        if (responseAsync.failed()) {
            String messageToFormat = "[Nextcloud@%s::postTokenEndpoint] An error has occurred during fetching endpoint : %s";
            PromiseHelper.reject(log, messageToFormat, this.getClass().getSimpleName(), responseAsync, promise);
        } else {
            HttpResponse<JsonObject> response = responseAsync.result();
            if (response.statusCode() == 400 || response.statusCode() == 401) {
                log.warn(String.format("[Nextcloud@%s::postTokenEndpoint] OAuth2 grant rejected : %s : %s",
                        this.getClass().getSimpleName(), response.statusCode(), response.statusMessage()));
                promise.fail(new OAuthTokenRejectedException(response.statusCode(), response.statusMessage()));
            } else if (response.statusCode() != 200) {
                String messageToFormat = "[Nextcloud@%s::postTokenEndpoint] Response status is not a HTTP 200 : %s : %s";
                HttpResponseHelper.reject(log, messageToFormat, this.getClass().getSimpleName(), response, promise);
            } else {
                promise.complete(new UserNextcloud.OAuthToken(response.body()));
            }
        }
    }

    @Override
    public Future<Void> persistOauthTokens(NextcloudConfig provider, String userId, UserNextcloud.OAuthToken token) {
        Promise<Void> promise = Promise.promise();
        // username is only set on insert (it is NOT NULL): the OAuth2 identity goes to oauth_user_id and must not
        // overwrite the account provisioned in password mode.
        String query = "INSERT INTO " + Nextcloud.DB_SCHEMA + ".user AS u (user_id, provider_id, username, oauth_user_id, access_token, refresh_token, token_expires_at, last_modified) " +
                " VALUES (?, ?, ?, ?, ?, ?, now() + (? || ' seconds')::interval, now()) " +
                " ON CONFLICT (user_id, provider_id) " +
                " DO UPDATE SET oauth_user_id = COALESCE(EXCLUDED.oauth_user_id, u.oauth_user_id), " +
                " access_token = EXCLUDED.access_token, refresh_token = EXCLUDED.refresh_token, " +
                " token_expires_at = EXCLUDED.token_expires_at, last_modified = now()";

        JsonArray param = new JsonArray()
                .add(userId)
                .add(provider.id())
                .add(token.nextcloudUserId() != null ? token.nextcloudUserId() : userId)
                .add(token.nextcloudUserId())
                .add(token.accessToken())
                .add(token.refreshToken())
                .add(token.expiresIn());

        Sql.getInstance().prepared(query, param, SqlResult.validUniqueResultHandler(event -> {
            if (event.isLeft()) {
                String messageToFormat = "[Nextcloud@%s::persistOauthTokens] An error has occurred during token persistence : %s";
                PromiseHelper.reject(log, messageToFormat, this.getClass().getSimpleName(), event, promise);
            } else {
                promise.complete();
            }
        }));
        return promise.future();
    }

    @Override
    public Future<Boolean> getOauthStatus(NextcloudConfig provider, String userId) {
        Promise<Boolean> promise = Promise.promise();
        String query = "SELECT access_token, refresh_token, (token_expires_at IS NOT NULL AND token_expires_at <= now()) AS token_expired " +
                "FROM " + Nextcloud.DB_SCHEMA + ".user WHERE user_id = ? AND provider_id = ?";
        JsonArray param = new JsonArray().add(userId).add(provider.id());
        Sql.getInstance().prepared(query, param, SqlResult.validUniqueResultHandler(event -> {
            if (event.isLeft()) {
                String messageToFormat = "[Nextcloud@%s::getOauthStatus] An error has occurred during oauth2 status check : %s";
                PromiseHelper.reject(log, messageToFormat, this.getClass().getSimpleName(), event, promise);
            } else {
                JsonObject row = event.right().getValue();
                // an expired token stays usable as long as it can be refreshed
                promise.complete(row != null && row.getString(Field.ACCESS_TOKEN, null) != null
                        && (!row.getBoolean(Field.TOKEN_EXPIRED, false) || row.getString(Field.REFRESH_TOKEN, null) != null));
            }
        }));
        return promise.future();
    }

    private static String stripTrailingSlash(String url) {
        return url != null && url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }

    /**
     * password generator
     *
     * @return generated password
     */
    private String generateUserPassword() {
        return new RandomStringGenerator.Builder()
                .withinRange(33, 45)
                .build()
                .generate(16);
    }
}
