package fr.openent.nextcloud.events;

import fr.openent.nextcloud.Nextcloud;
import io.vertx.core.Future;
import io.vertx.core.Handler;
import io.vertx.core.Promise;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import io.vertx.core.logging.Logger;
import io.vertx.core.logging.LoggerFactory;
import org.entcore.common.sql.Sql;
import org.entcore.common.sql.SqlResult;
import org.entcore.common.sql.SqlStatementsBuilder;
import org.entcore.common.user.RepositoryEvents;


import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * Reacts to the ENT directory events. When ENT users are deleted, their Nextcloud sessions (app passwords and OAuth2
 * tokens, on every provider) are removed. When duplicate users are merged, the OAuth2 links of the disappearing user
 * go to the kept user. Nextcloud accounts and files are left untouched on the Nextcloud servers.
 */
public class NextcloudRepositoryEvents implements RepositoryEvents {
    private static final Logger log = LoggerFactory.getLogger(NextcloudRepositoryEvents.class);
    private static final String ID = "id";

    @Override
    public void deleteUsers(JsonArray users, Handler<List<ResourceChanges>> handler) {
        final List<String> userIds = users == null ? new ArrayList<>() : users.stream()
                .filter(JsonObject.class::isInstance)
                .map(user -> ((JsonObject) user).getString(ID))
                .filter(Objects::nonNull)
                .distinct()
                .collect(Collectors.toList());
        deleteSessions(userIds)
                .onSuccess(v -> log.info("[Nextcloud@NextcloudRepositoryEvents::deleteUsers] Nextcloud sessions removed for users " + userIds))
                .onFailure(err -> log.error("[Nextcloud@NextcloudRepositoryEvents::deleteUsers] Failed to remove Nextcloud sessions of users "
                        + userIds + " : " + err.getMessage()))
                .onComplete(ar -> handler.handle(new ArrayList<>()));
    }

    /**
     * Two duplicate ENT users have been merged: {@code deletedUserId} has disappeared from the directory without any
     * delete-users event. Its sessions are handled in one transaction:
     * <ul>
     *     <li>an OAuth2 link (tokens) on a provider goes to the kept user, unless the kept user already has a session
     *     on that provider. The OAuth2 identity does not depend on the ENT identifier; the app password, if any, is
     *     dropped: its Nextcloud login is the disappearing user's ENT identifier;</li>
     *     <li>every other session of the disappearing user is removed. In password mode, its Nextcloud account (login =
     *     its ENT identifier) is not reachable from the kept user anymore.</li>
     * </ul>
     */
    @Override
    public void mergeUsers(String keptUserId, String deletedUserId) {
        mergeSessions(keptUserId, deletedUserId)
                .onSuccess(v -> log.info("[Nextcloud@NextcloudRepositoryEvents::mergeUsers] Nextcloud sessions of user "
                        + deletedUserId + " merged into user " + keptUserId))
                .onFailure(err -> log.error("[Nextcloud@NextcloudRepositoryEvents::mergeUsers] Failed to merge Nextcloud sessions of user "
                        + deletedUserId + " into user " + keptUserId + " : " + err.getMessage()));
    }

    Future<Void> mergeSessions(String keptUserId, String deletedUserId) {
        if (keptUserId == null || deletedUserId == null || keptUserId.equals(deletedUserId)) {
            return Future.succeededFuture();
        }
        final String table = Nextcloud.DB_SCHEMA + ".user";
        final SqlStatementsBuilder statements = new SqlStatementsBuilder()
                .prepared("UPDATE " + table + " AS d SET user_id = ?, password = NULL, last_modified = now() " +
                                "WHERE d.user_id = ? AND (d.access_token IS NOT NULL OR d.refresh_token IS NOT NULL) " +
                                "AND NOT EXISTS (SELECT 1 FROM " + table + " k WHERE k.user_id = ? AND k.provider_id = d.provider_id)",
                        new JsonArray().add(keptUserId).add(deletedUserId).add(keptUserId))
                .prepared("DELETE FROM " + table + " WHERE user_id = ?", new JsonArray().add(deletedUserId));
        final Promise<Void> promise = Promise.promise();
        Sql.getInstance().transaction(statements.build(), SqlResult.validResultsHandler(event -> {
            if (event.isLeft()) {
                promise.fail(event.left().getValue());
            } else {
                promise.complete();
            }
        }));
        return promise.future();
    }

    /**
     * @param userIds ENT user identifiers
     * @return Future completed once the sessions of these users are removed, on every provider
     */
    Future<Void> deleteSessions(List<String> userIds) {
        if (userIds.isEmpty()) {
            return Future.succeededFuture();
        }
        final Promise<Void> promise = Promise.promise();
        final String query = "DELETE FROM " + Nextcloud.DB_SCHEMA + ".user WHERE user_id IN " + Sql.listPrepared(userIds);
        Sql.getInstance().prepared(query, new JsonArray(userIds), SqlResult.validRowsResultHandler(event -> {
            if (event.isLeft()) {
                promise.fail(event.left().getValue());
            } else {
                promise.complete();
            }
        }));
        return promise.future();
    }
}
