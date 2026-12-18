package fr.openent.nextcloud.events;

import io.vertx.core.Vertx;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import io.vertx.ext.unit.Async;
import io.vertx.ext.unit.TestContext;
import io.vertx.ext.unit.junit.VertxUnitRunner;
import org.entcore.common.sql.Sql;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.ArrayList;
import java.util.List;

@RunWith(VertxUnitRunner.class)
public class NextcloudRepositoryEventsTest {

    private static final String SQL_ADDRESS = "fr.openent.next.repository";

    private Vertx vertx;
    private final List<JsonObject> statements = new ArrayList<>();

    @Before
    public void setUp() {
        vertx = Vertx.vertx();
        Sql.getInstance().init(vertx.eventBus(), SQL_ADDRESS);
        statements.clear();
        vertx.eventBus().<JsonObject>consumer(SQL_ADDRESS, message -> {
            statements.add(message.body());
            if ("transaction".equals(message.body().getString("action"))) {
                final JsonObject result = new JsonObject().put("fields", new JsonArray()).put("results", new JsonArray());
                message.reply(new JsonObject().put("status", "ok").put("results", new JsonArray().add(result).add(result.copy())));
            } else {
                message.reply(new JsonObject().put("status", "ok").put("rows", 2));
            }
        });
    }

    @After
    public void tearDown(TestContext ctx) {
        vertx.close(ctx.asyncAssertSuccess());
    }

    @Test
    public void deletedUsersSessionsAreRemovedOnEveryProvider(TestContext ctx) {
        Async async = ctx.async();
        JsonArray users = new JsonArray()
                .add(new JsonObject().put("id", "user1").put("login", "jean.dupont"))
                .add(new JsonObject().put("id", "user2"))
                .add(new JsonObject().put("id", "user1"))
                .add(new JsonObject().put("login", "no.id"));

        new NextcloudRepositoryEvents().deleteUsers(users, changes -> {
            ctx.assertEquals(1, statements.size());
            ctx.assertEquals("DELETE FROM nextcloud.user WHERE user_id IN (?,?)", statements.get(0).getString("statement"));
            ctx.assertEquals(new JsonArray().add("user1").add("user2"), statements.get(0).getJsonArray("values"));
            ctx.assertTrue(changes.isEmpty());
            async.complete();
        });
    }

    @Test
    public void noUserNoQuery(TestContext ctx) {
        Async async = ctx.async();

        new NextcloudRepositoryEvents().deleteUsers(new JsonArray(), changes -> {
            ctx.assertTrue(statements.isEmpty());
            async.complete();
        });
    }

    @Test
    public void mergeMovesOAuthLinksToKeptUserThenRemovesDeletedUserSessions(TestContext ctx) {
        new NextcloudRepositoryEvents().mergeSessions("kept", "deleted").onComplete(ctx.asyncAssertSuccess(v -> {
            ctx.assertEquals(1, statements.size());
            ctx.assertEquals("transaction", statements.get(0).getString("action"));
            JsonArray transaction = statements.get(0).getJsonArray("statements");
            ctx.assertEquals(2, transaction.size());
            ctx.assertEquals("UPDATE nextcloud.user AS d SET user_id = ?, password = NULL, last_modified = now() " +
                    "WHERE d.user_id = ? AND (d.access_token IS NOT NULL OR d.refresh_token IS NOT NULL) " +
                    "AND NOT EXISTS (SELECT 1 FROM nextcloud.user k WHERE k.user_id = ? AND k.provider_id = d.provider_id)",
                    transaction.getJsonObject(0).getString("statement"));
            ctx.assertEquals(new JsonArray().add("kept").add("deleted").add("kept"), transaction.getJsonObject(0).getJsonArray("values"));
            ctx.assertEquals("DELETE FROM nextcloud.user WHERE user_id = ?", transaction.getJsonObject(1).getString("statement"));
            ctx.assertEquals(new JsonArray().add("deleted"), transaction.getJsonObject(1).getJsonArray("values"));
        }));
    }

    @Test
    public void mergeWithSameOrMissingUserDoesNothing(TestContext ctx) {
        NextcloudRepositoryEvents events = new NextcloudRepositoryEvents();
        events.mergeSessions("same", "same")
                .compose(v -> events.mergeSessions(null, "deleted"))
                .compose(v -> events.mergeSessions("kept", null))
                .onComplete(ctx.asyncAssertSuccess(v -> ctx.assertTrue(statements.isEmpty())));
    }
}
