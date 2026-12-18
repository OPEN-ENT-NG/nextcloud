package fr.openent.nextcloud.controller;

import fr.openent.nextcloud.config.NextcloudConfig;
import fr.openent.nextcloud.config.NextcloudProviderRegistry;
import fr.openent.nextcloud.core.constants.Field;
import fr.openent.nextcloud.core.exceptions.SessionMissingException;
import fr.openent.nextcloud.helper.ProviderRequestHelper;
import fr.openent.nextcloud.model.OAuthState;
import fr.openent.nextcloud.model.UserNextcloud;
import fr.openent.nextcloud.security.OwnerFilter;
import fr.openent.nextcloud.security.ProviderAccess;
import fr.openent.nextcloud.service.ServiceFactory;
import fr.openent.nextcloud.service.UserService;
import fr.wseduc.rs.ApiDoc;
import fr.wseduc.rs.Delete;
import fr.wseduc.rs.Get;
import fr.wseduc.security.ActionType;
import fr.wseduc.security.SecuredAction;
import fr.wseduc.webutils.http.Renders;
import fr.wseduc.webutils.request.CookieHelper;
import io.vertx.core.http.HttpServerRequest;
import io.vertx.core.json.Json;
import io.vertx.core.json.JsonObject;
import org.entcore.common.controller.ControllerHelper;
import org.entcore.common.http.filter.ResourceFilter;
import org.entcore.common.user.UserUtils;

import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;


public class UserController extends ControllerHelper {

    private final UserService userService;
    private final NextcloudProviderRegistry providerRegistry;

    private static final String OAUTH_STATE_COOKIE = "nextcloud_oauth_state";
    private static final int OAUTH_STATE_TTL_SECONDS = 600;
    private static final String OAUTH_AUTHORIZE_ENDPOINT = "/apps/oauth2/authorize";
    private static final String OAUTH_UNSUPPORTED = "nextcloud.oauth.unsupported";
    private static final String NEXTCLOUD_CONNECTED = "nextcloud-connected";

    public UserController(ServiceFactory serviceFactory) {
        this.userService = serviceFactory.userService();
        this.providerRegistry = serviceFactory.providerRegistry();
    }

    @Get("/user/:userid/provide/token")
    @ApiDoc("Provide nextcloud token")
    @SecuredAction(value = "", type = ActionType.RESOURCE)
    @ResourceFilter(ProviderAccess.class)
    public void provideUserSession(HttpServerRequest request) {
        final NextcloudConfig provider = ProviderRequestHelper.resolveOrNotFound(providerRegistry, request);
        if (provider == null) return;
        UserUtils.getUserInfos(eb, request, user -> {
            UserNextcloud.RequestBody userCreationBody = new UserNextcloud.RequestBody()
                    .setUserId(user.getUserId())
                    .setDisplayName(user.getUsername());
            userService.provideUserSession(provider, userCreationBody)
                    .onSuccess(userNextcloud -> renderJson(request, new JsonObject().put(Field.STATUS, Field.OK)))
                    .onFailure(err -> renderError(request));
        });
    }

    @Get("/user/:userid")
    @ApiDoc("get user info view")
    @SecuredAction(value = "", type = ActionType.RESOURCE)
    @ResourceFilter(ProviderAccess.class)
    public void getUserInfo(HttpServerRequest request) {
        final NextcloudConfig provider = ProviderRequestHelper.resolveOrNotFound(providerRegistry, request);
        if (provider == null) return;
        String userId = request.getParam(Field.USERID);
        userService.getUserInfo(provider, userId)
                .onSuccess(userNextcloud -> renderJson(request, userNextcloud.toJSON()))
                .onFailure(err -> {
                    if (err instanceof SessionMissingException) {
                        renderJson(request, new JsonObject().put(Field.ERROR, SessionMissingException.CODE), 401);
                    } else {
                        renderError(request);
                    }
                });
    }

    @Get("user/oauth2/init")
    @ApiDoc("Init oauth2 login flow")
    @SecuredAction(value = "", type = ActionType.RESOURCE)
    @ResourceFilter(ProviderAccess.class)
    public void initOauth2LoginFlow(HttpServerRequest request) {
        final NextcloudConfig nextcloudConfig = ProviderRequestHelper.resolveOrNotFound(providerRegistry, request);
        if (nextcloudConfig == null) return;
        if (!nextcloudConfig.supportsOAuth()) {
            badRequest(request, OAUTH_UNSUPPORTED);
            return;
        }
        UserUtils.getUserInfos(eb, request, user -> {
            if (user == null) {
                unauthorized(request);
                return;
            }
            final OAuthState oauthState = OAuthState.create(nextcloudConfig.id());
            final String state = oauthState.state();
            CookieHelper.getInstance().setSigned(OAUTH_STATE_COOKIE, oauthState.toCookieValue(), OAUTH_STATE_TTL_SECONDS, request);
            final String host = nextcloudConfig.oauthHost().endsWith("/")
                    ? nextcloudConfig.oauthHost().substring(0, nextcloudConfig.oauthHost().length() - 1)
                    : nextcloudConfig.oauthHost();

            final String encodedOauthClientId = urlEncode( nextcloudConfig.oauthClientId());
            final String encodedOauthState = urlEncode(state);
            final String encodedRedirectUri = urlEncode(nextcloudConfig.oauthRedirectUri());

            final String authorizeUrl = host + OAUTH_AUTHORIZE_ENDPOINT
                    + "?" + Field.RESPONSE_TYPE + "=" + Field.CODE
                    + "&" + Field.OAUTH_CLIENT_ID + "=" + encodedOauthClientId
                    + "&" + Field.STATE + "=" + encodedOauthState
                    + "&" + Field.REDIRECT_URI + "=" + encodedRedirectUri;
            request.response().putHeader("Location", authorizeUrl).setStatusCode(302).end();
        });
    }

    @Get("user/oauth2/client")
    @ApiDoc("OAuth2 callback : exchange authorization code for a token and notify the opener")
    @SecuredAction(value = "", type = ActionType.AUTHENTICATED)
    public void oauth2Callback(HttpServerRequest request) {
        final String code = request.getParam(Field.CODE);
        final String receivedState = request.getParam(Field.STATE);
        final OAuthState oauthState = OAuthState.fromCookieValue(CookieHelper.getInstance().getSigned(OAUTH_STATE_COOKIE, request));
        CookieHelper.getInstance().setSigned(OAUTH_STATE_COOKIE, "", 0, request);

        if (code == null || oauthState == null || !oauthState.matches(receivedState)) {
            renderOauthError(request);
            return;
        }
        // the provider comes from the signed cookie, and must still be one of the request host's providers
        final NextcloudConfig provider = this.providerRegistry.resolve(Renders.getHost(request), oauthState.providerId()).orElse(null);
        if (provider == null || !provider.supportsOAuth()) {
            renderOauthError(request);
            return;
        }

        UserUtils.getUserInfos(eb, request, user -> {
            // the right may have been withdrawn since the flow started
            if (user == null || !ProviderAccess.hasRight(user, provider)) {
                renderOauthError(request);
                return;
            }
            userService.exchangeAuthorizationCode(provider, code)
                    .compose(token -> userService.persistOauthTokens(provider, user.getUserId(), token))
                    .onSuccess(v -> renderOauthSuccess(request, provider))
                    .onFailure(err -> renderOauthError(request));
        });
    }

    /**
     * Render the popup landing page notifying the opener of a successful connection to a provider.
     */
    private void renderOauthSuccess(HttpServerRequest request, NextcloudConfig provider) {
        final String origin = Json.encode(Renders.getScheme(request) + "://" + Renders.getHost(request));
        final String message = new JsonObject()
                .put(Field.TYPE, NEXTCLOUD_CONNECTED)
                .put(Field.PROVIDERID_CAMEL, provider.id())
                .encode()
                .replace("<", "\\u003c");
        final String html = "<!DOCTYPE html><html><body><script>"
                + "window.opener.postMessage(" + message + ", " + origin + ");"
                + "window.close();"
                + "</script></body></html>";
        request.response().putHeader("Content-Type", "text/html; charset=utf-8").end(html);
    }

    /**
     * Render an error landing page ; no postMessage is sent to the opener.
     */
    private void renderOauthError(HttpServerRequest request) {
        final String html = "<!DOCTYPE html><html><body>Nextcloud authorization failed.</body></html>";
        request.response().setStatusCode(400).putHeader("Content-Type", "text/html; charset=utf-8").end(html);
    }

    private static String urlEncode(String value) {
        try {
            return URLEncoder.encode(value, StandardCharsets.UTF_8.toString());
        } catch (UnsupportedEncodingException e) {
            throw new IllegalStateException(e);
        }
    }

    @Get("/user/:userid/oauth2/status")
    @ApiDoc("Get Nextcloud OAuth2 connection status")
    @SecuredAction(value = "", type = ActionType.RESOURCE)
    @ResourceFilter(ProviderAccess.class)
    public void oauth2Status(HttpServerRequest request) {
        final NextcloudConfig provider = ProviderRequestHelper.resolveOrNotFound(providerRegistry, request);
        if (provider == null) return;
        String userId = request.getParam(Field.USERID);
        userService.getOauthStatus(provider, userId)
                .onSuccess(connected -> renderJson(request, new JsonObject().put(Field.CONNECTED, connected)))
                .onFailure(err -> renderError(request));
    }


    @Delete("/user/:userid/oauth2")
    @ApiDoc("Unlink the user's Nextcloud OAuth2 account (owner only: still allowed once the provider right is withdrawn)")
    @SecuredAction(value = "", type = ActionType.RESOURCE)
    @ResourceFilter(OwnerFilter.class)
    public void unlinkOauthAccount(HttpServerRequest request) {
        final NextcloudConfig provider = ProviderRequestHelper.resolveOrNotFound(providerRegistry, request);
        if (provider == null) return;
        String userId = request.getParam(Field.USERID);
        userService.unlinkOauthAccount(provider, userId)
                .onSuccess(v -> renderJson(request, new JsonObject().put(Field.STATUS, Field.OK)))
                .onFailure(err -> renderError(request));
    }
}
