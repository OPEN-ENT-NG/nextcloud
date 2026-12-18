package fr.openent.nextcloud.service.impl;

import fr.openent.nextcloud.config.NextcloudConfig;
import fr.openent.nextcloud.core.exceptions.SessionMissingException;
import fr.openent.nextcloud.service.ServiceFactory;
import fr.openent.nextcloud.service.UserService;
import io.vertx.core.AsyncResult;
import io.vertx.core.Future;
import io.vertx.core.Handler;
import io.vertx.core.MultiMap;
import io.vertx.core.Vertx;
import io.vertx.core.buffer.Buffer;
import io.vertx.core.eventbus.Message;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import io.vertx.ext.unit.TestContext;
import io.vertx.ext.unit.junit.VertxUnitRunner;
import io.vertx.ext.web.client.HttpRequest;
import io.vertx.ext.web.client.HttpResponse;
import io.vertx.ext.web.client.WebClient;
import org.entcore.common.sql.Sql;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mockito;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * Session loading of a user on a provider: missing session, expired OAuth2 token, refresh, unlinking.
 * SQL statements are answered by a fake persistor; Nextcloud's token endpoint by a mocked web client.
 */
@RunWith(VertxUnitRunner.class)
public class UserSessionTest {

    private static final String SQL_ADDRESS = "fr.openent.next.session";
    private static final NextcloudConfig NUAGE = new NextcloudConfig("nc-nuage", new JsonObject()
            .put("nextcloud-host", "https://nuage.example.fr/")
            .put("oauth-client", new JsonObject().put("client-id", "id").put("client-secret", "secret")));

    private Vertx vertx;
    private WebClient webClient;
    private UserService userService;
    private final List<JsonObject> statements = new ArrayList<>();

    @Before
    public void setUp() {
        vertx = Vertx.vertx();
        webClient = Mockito.mock(WebClient.class);
        userService = new DefaultUserService(new ServiceFactory(vertx, null, null, null, null, webClient, null));
        Sql.getInstance().init(vertx.eventBus(), SQL_ADDRESS);
        statements.clear();
    }

    @After
    public void tearDown(TestContext ctx) {
        vertx.close(ctx.asyncAssertSuccess());
    }

    /**
     * Answer SQL statements: SELECTs with the rows given by the function (called with the index of the SELECT),
     * UPDATEs with one updated row.
     */
    private void fakeSql(Function<Integer, JsonObject> selectRow) {
        final int[] selects = {0};
        vertx.eventBus().<JsonObject>consumer(SQL_ADDRESS, message -> {
            final JsonObject body = message.body();
            statements.add(body);
            if (body.getString("statement").startsWith("SELECT")) {
                replyRow(message, selectRow.apply(selects[0]++));
            } else {
                message.reply(new JsonObject().put("status", "ok").put("rows", 1));
            }
        });
    }

    private static void replyRow(Message<JsonObject> message, JsonObject row) {
        final JsonArray fields = new JsonArray();
        final JsonArray values = new JsonArray();
        if (row != null) {
            row.forEach(entry -> {
                fields.add(entry.getKey());
                values.add(entry.getValue());
            });
        }
        message.reply(new JsonObject().put("status", "ok").put("fields", fields)
                .put("results", row == null ? new JsonArray() : new JsonArray().add(values)));
    }

    private static JsonObject row(String password, String accessToken, String refreshToken, boolean expired) {
        final Map<String, Object> row = new LinkedHashMap<>();
        row.put("user_id", "entUserId");
        row.put("username", "nuage.login");
        row.put("password", password);
        row.put("access_token", accessToken);
        row.put("refresh_token", refreshToken);
        row.put("oauth_user_id", accessToken == null ? null : "nuage.login");
        row.put("token_expired", expired);
        return new JsonObject(row);
    }

    /**
     * Mock Nextcloud's token endpoint: a response with the given status, or a network failure when status is 0.
     */
    @SuppressWarnings("unchecked")
    private void tokenEndpointAnswers(int status, JsonObject body) {
        final HttpRequest<Buffer> request = Mockito.mock(HttpRequest.class);
        final HttpRequest<JsonObject> jsonRequest = Mockito.mock(HttpRequest.class);
        Mockito.doReturn(request).when(webClient).postAbs(Mockito.anyString());
        Mockito.doReturn(request).when(request).basicAuthentication(Mockito.anyString(), Mockito.anyString());
        Mockito.doReturn(jsonRequest).when(request).as(Mockito.any());
        Mockito.doAnswer(invocation -> {
            final Handler<AsyncResult<HttpResponse<JsonObject>>> handler = invocation.getArgument(1);
            if (status == 0) {
                handler.handle(Future.failedFuture("connection refused"));
            } else {
                final HttpResponse<JsonObject> response = Mockito.mock(HttpResponse.class);
                Mockito.doReturn(status).when(response).statusCode();
                Mockito.doReturn("status " + status).when(response).statusMessage();
                Mockito.doReturn(body).when(response).body();
                handler.handle(Future.succeededFuture(response));
            }
            return null;
        }).when(jsonRequest).sendForm(Mockito.any(MultiMap.class), Mockito.<Handler<AsyncResult<HttpResponse<JsonObject>>>>any());
    }

    private long updates() {
        return statements.stream().filter(s -> s.getString("statement").startsWith("UPDATE")).count();
    }

    @Test
    public void noSessionOnProviderIsMissing(TestContext ctx) {
        fakeSql(i -> null);

        userService.getRequiredUserSession(NUAGE, "entUserId").onComplete(ctx.asyncAssertFailure(err ->
                ctx.assertTrue(err instanceof SessionMissingException)));
    }

    @Test
    public void validAccessTokenIsUsed(TestContext ctx) {
        fakeSql(i -> row(null, "access", "refresh", false));

        userService.getRequiredUserSession(NUAGE, "entUserId").onComplete(ctx.asyncAssertSuccess(session -> {
            ctx.assertEquals("access", session.accessToken());
            ctx.assertEquals("nuage.login", session.webdavUserId());
        }));
    }

    @Test
    public void expiredTokenWithoutRefreshTokenFallsBackToAppPassword(TestContext ctx) {
        fakeSql(i -> row("appPassword", "access", null, true));

        userService.getRequiredUserSession(NUAGE, "entUserId").onComplete(ctx.asyncAssertSuccess(session -> {
            ctx.assertFalse(session.hasOAuthAccessToken());
            ctx.assertEquals("appPassword", session.token());
            ctx.assertEquals("entUserId", session.webdavUserId());
        }));
    }

    @Test
    public void expiredTokenWithoutRefreshTokenNorAppPasswordIsMissing(TestContext ctx) {
        fakeSql(i -> row(null, "access", null, true));

        userService.getRequiredUserSession(NUAGE, "entUserId").onComplete(ctx.asyncAssertFailure(err ->
                ctx.assertTrue(err instanceof SessionMissingException)));
    }

    @Test
    public void expiredTokenIsRefreshed(TestContext ctx) {
        fakeSql(i -> row(null, "access", "refresh", true));
        tokenEndpointAnswers(200, new JsonObject().put("access_token", "newAccess").put("refresh_token", "newRefresh")
                .put("expires_in", 3600L).put("user_id", "nuage.login"));

        userService.getRequiredUserSession(NUAGE, "entUserId").onComplete(ctx.asyncAssertSuccess(session -> {
            ctx.assertEquals("newAccess", session.accessToken());
            ctx.assertTrue(statements.stream().anyMatch(s -> s.getString("statement").startsWith("INSERT")));
        }));
    }

    @Test
    public void rejectedRefreshClearsTokensIfUnchangedThenSessionIsMissing(TestContext ctx) {
        // first SELECT: expired token; reload after the refused refresh: tokens cleared
        fakeSql(i -> i == 0 ? row(null, "access", "refresh", true) : row(null, null, null, false));
        tokenEndpointAnswers(400, new JsonObject().put("error", "invalid_grant"));

        userService.getRequiredUserSession(NUAGE, "entUserId").onComplete(ctx.asyncAssertFailure(err -> {
            ctx.assertTrue(err instanceof SessionMissingException);
            final JsonObject update = statements.stream()
                    .filter(s -> s.getString("statement").startsWith("UPDATE")).findFirst().orElse(null);
            ctx.assertNotNull(update);
            ctx.assertTrue(update.getString("statement").endsWith("AND refresh_token = ?"));
            ctx.assertEquals(new JsonArray().add("entUserId").add("nc-nuage").add("refresh"), update.getJsonArray("values"));
        }));
    }

    @Test
    public void rejectedRefreshAfterConcurrentRefreshUsesTheNewToken(TestContext ctx) {
        // a concurrent request has rotated the tokens: the conditional UPDATE changes nothing, the reload finds them
        fakeSql(i -> i == 0 ? row(null, "access", "refresh", true) : row(null, "rotatedAccess", "rotatedRefresh", false));
        tokenEndpointAnswers(400, new JsonObject().put("error", "invalid_grant"));

        userService.getRequiredUserSession(NUAGE, "entUserId").onComplete(ctx.asyncAssertSuccess(session ->
                ctx.assertEquals("rotatedAccess", session.accessToken())));
    }

    @Test
    public void refreshNetworkErrorKeepsTokens(TestContext ctx) {
        fakeSql(i -> row(null, "access", "refresh", true));
        tokenEndpointAnswers(0, null);

        userService.getRequiredUserSession(NUAGE, "entUserId").onComplete(ctx.asyncAssertFailure(err -> {
            ctx.assertFalse(err instanceof SessionMissingException);
            ctx.assertEquals(0L, updates());
        }));
    }

    @Test
    public void unlinkClearsTokensOfTheProvider(TestContext ctx) {
        fakeSql(i -> null);

        userService.unlinkOauthAccount(NUAGE, "entUserId").onComplete(ctx.asyncAssertSuccess(v -> {
            ctx.assertEquals(1, statements.size());
            ctx.assertEquals("UPDATE nextcloud.user SET access_token = NULL, refresh_token = NULL, token_expires_at = NULL, " +
                    "last_modified = now() WHERE user_id = ? AND provider_id = ?", statements.get(0).getString("statement"));
            ctx.assertEquals(new JsonArray().add("entUserId").add("nc-nuage"), statements.get(0).getJsonArray("values"));
        }));
    }

    @Test
    public void expiredTokenWithoutRefreshTokenIsNotConnected(TestContext ctx) {
        fakeSql(i -> row(null, "access", null, true));

        userService.getOauthStatus(NUAGE, "entUserId").onComplete(ctx.asyncAssertSuccess(connected ->
                ctx.assertFalse(connected)));
    }

    @Test
    public void expiredTokenWithRefreshTokenIsConnected(TestContext ctx) {
        fakeSql(i -> row(null, "access", "refresh", true));

        userService.getOauthStatus(NUAGE, "entUserId").onComplete(ctx.asyncAssertSuccess(connected ->
                ctx.assertTrue(connected)));
    }

    @Test
    @SuppressWarnings("unchecked")
    public void userInfoWithoutAdminCredentialIsReadWithTheUserToken(TestContext ctx) {
        fakeSql(i -> row(null, "access", "refresh", false));
        final HttpRequest<Buffer> request = Mockito.mock(HttpRequest.class);
        final HttpRequest<JsonObject> jsonRequest = Mockito.mock(HttpRequest.class);
        Mockito.doReturn(request).when(webClient).getAbs(Mockito.anyString());
        Mockito.doReturn(request).when(request).bearerTokenAuthentication(Mockito.anyString());
        Mockito.doReturn(request).when(request).putHeader(Mockito.anyString(), Mockito.anyString());
        Mockito.doReturn(jsonRequest).when(request).as(Mockito.any());
        Mockito.doReturn(jsonRequest).when(jsonRequest).addQueryParam(Mockito.anyString(), Mockito.anyString());
        Mockito.doAnswer(invocation -> {
            final Handler<AsyncResult<HttpResponse<JsonObject>>> handler = invocation.getArgument(0);
            final HttpResponse<JsonObject> response = Mockito.mock(HttpResponse.class);
            Mockito.doReturn(200).when(response).statusCode();
            Mockito.doReturn(new JsonObject().put("ocs", new JsonObject().put("data", new JsonObject()
                    .put("id", "nuage.login")
                    .put("quota", new JsonObject().put("used", 42).put("total", 1000L))))).when(response).body();
            handler.handle(Future.succeededFuture(response));
            return null;
        }).when(jsonRequest).send(Mockito.<Handler<AsyncResult<HttpResponse<JsonObject>>>>any());

        userService.getUserInfo(NUAGE, "entUserId").onComplete(ctx.asyncAssertSuccess(user -> {
            Mockito.verify(webClient).getAbs("https://nuage.example.fr//ocs/v1.php/cloud/user");
            Mockito.verify(request).bearerTokenAuthentication("access");
            ctx.assertEquals("nuage.login", user.id());
            ctx.assertEquals(42L, user.toJSON().getJsonObject("quota").getLong("used"));
        }));
    }

    @Test
    public void userInfoWithoutAdminCredentialNorSessionIsMissing(TestContext ctx) {
        fakeSql(i -> null);

        userService.getUserInfo(NUAGE, "entUserId").onComplete(ctx.asyncAssertFailure(err ->
                ctx.assertTrue(err instanceof SessionMissingException)));
    }
}
