package fr.openent.nextcloud.service.impl;

import fr.openent.nextcloud.config.NextcloudConfig;
import fr.openent.nextcloud.model.UserNextcloud;
import fr.openent.nextcloud.service.ServiceFactory;
import fr.openent.nextcloud.service.UserService;
import io.vertx.core.Vertx;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import io.vertx.ext.unit.Async;
import io.vertx.ext.unit.TestContext;
import io.vertx.ext.unit.junit.VertxUnitRunner;
import org.entcore.common.sql.Sql;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(VertxUnitRunner.class)
public class UserServiceTest {

    private Vertx vertx;

    private UserService userService;

    @Before
    public void setUp() {
        vertx = Vertx.vertx();
        ServiceFactory serviceFactory = new ServiceFactory(vertx, null, null, null, null, null, null);
        this.userService = new DefaultUserService(serviceFactory);
        Sql.getInstance().init(vertx.eventBus(), "fr.openent.next");
    }

    @Test
    public void testGetUserSession(TestContext ctx) throws Exception{
        Async async = ctx.async();
        vertx.eventBus().consumer("fr.openent.next", message -> {
            JsonObject body = (JsonObject) message.body();
            ctx.assertEquals(body.getString("statement"), "SELECT *, (token_expires_at IS NOT NULL AND token_expires_at <= now()) AS token_expired " +
                    "FROM nextcloud.user WHERE user_id = ? AND provider_id = ?");
            ctx.assertEquals(body.getJsonArray("values"), new JsonArray()
                    .add("userId")
                    .add("nc-nuage"));
            async.complete();
        });

        this.userService.getUserSession(new NextcloudConfig("nc-nuage", new JsonObject()), "userId");
    }

    @Test
    public void testPersistOauthTokensDoesNotOverwriteUsername(TestContext ctx) {
        Async async = ctx.async();
        vertx.eventBus().consumer("fr.openent.next", message -> {
            JsonObject body = (JsonObject) message.body();
            ctx.assertEquals(body.getString("statement"), "INSERT INTO nextcloud.user AS u (user_id, provider_id, username, oauth_user_id, " +
                    "access_token, refresh_token, token_expires_at, last_modified)  VALUES (?, ?, ?, ?, ?, ?, now() + (? || ' seconds')::interval, now()) " +
                    " ON CONFLICT (user_id, provider_id)  DO UPDATE SET oauth_user_id = COALESCE(EXCLUDED.oauth_user_id, u.oauth_user_id), " +
                    " access_token = EXCLUDED.access_token, refresh_token = EXCLUDED.refresh_token, " +
                    " token_expires_at = EXCLUDED.token_expires_at, last_modified = now()");
            ctx.assertEquals(body.getJsonArray("values"), new JsonArray()
                    .add("userId").add("nc-nuage").add("nuage.login").add("nuage.login")
                    .add("access").add("refresh").add(3600L));
            async.complete();
        });

        this.userService.persistOauthTokens(new NextcloudConfig("nc-nuage", new JsonObject()), "userId",
                new UserNextcloud.OAuthToken(new JsonObject()
                        .put("access_token", "access").put("refresh_token", "refresh")
                        .put("expires_in", 3600L).put("user_id", "nuage.login")));
    }

    @Test
    public void testGetOauthStatusIsScopedByProvider(TestContext ctx) {
        Async async = ctx.async();
        vertx.eventBus().consumer("fr.openent.next", message -> {
            JsonObject body = (JsonObject) message.body();
            ctx.assertEquals(body.getString("statement"), "SELECT access_token, refresh_token, (token_expires_at IS NOT NULL AND token_expires_at <= now()) AS token_expired " +
                    "FROM nextcloud.user WHERE user_id = ? AND provider_id = ?");
            ctx.assertEquals(body.getJsonArray("values"), new JsonArray().add("userId").add("default"));
            async.complete();
        });

        this.userService.getOauthStatus(new NextcloudConfig(new JsonObject()), "userId");
    }

    @Test
    public void testProvideUserSessionWithoutAdminCredentialDoesNothing(TestContext ctx) {
        this.userService.provideUserSession(new NextcloudConfig("nc-nuage", new JsonObject()),
                        new UserNextcloud.RequestBody().setUserId("userId"))
                .onComplete(ctx.asyncAssertSuccess());
    }
}
