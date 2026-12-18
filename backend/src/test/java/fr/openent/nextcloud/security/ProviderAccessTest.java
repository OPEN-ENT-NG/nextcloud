package fr.openent.nextcloud.security;

import fr.openent.nextcloud.config.NextcloudProviderRegistry;
import io.vertx.core.MultiMap;
import io.vertx.core.http.HttpServerRequest;
import io.vertx.core.json.JsonObject;
import org.entcore.common.user.UserInfos;
import org.junit.Before;
import org.junit.Test;
import org.mockito.Mockito;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertEquals;

public class ProviderAccessTest {

    private static final String HOST = "ent.example.fr";

    private NextcloudProviderRegistry registry;

    @Before
    public void setUp() {
        final JsonObject nextcloud = new JsonObject().put("nextcloud-host", "https://nc.example.fr/");
        final JsonObject nuage = new JsonObject().put("nextcloud-host", "https://nuage.example.fr/").put("right", "nuage");
        registry = NextcloudProviderRegistry.fromConfig(new JsonObject().put("nextcloud-providers", new JsonObject()
                .put(HOST, new JsonObject().put("providers", new JsonObject().put("default", nextcloud).put("nc-nuage", nuage)))
                .put("ent-nuage-only.example.fr", new JsonObject().put("default", "nc-nuage")
                        .put("providers", new JsonObject().put("nc-nuage", nuage)))));
    }

    private static UserInfos user(String userId, String... rights) {
        final UserInfos user = new UserInfos();
        user.setUserId(userId);
        final List<UserInfos.Action> actions = new ArrayList<>();
        for (String right : rights) {
            final UserInfos.Action action = new UserInfos.Action();
            action.setDisplayName(right);
            actions.add(action);
        }
        user.setAuthorizedActions(actions);
        return user;
    }

    private static HttpServerRequest request(String host, String userId, String provider) {
        final HttpServerRequest request = Mockito.mock(HttpServerRequest.class);
        Mockito.when(request.headers()).thenReturn(MultiMap.caseInsensitiveMultiMap().add("Host", host));
        Mockito.when(request.getParam("userid")).thenReturn(userId);
        Mockito.when(request.getParam("provider")).thenReturn(provider);
        return request;
    }

    private boolean providerAccess(HttpServerRequest request, UserInfos user) {
        final AtomicReference<Boolean> granted = new AtomicReference<>();
        new ProviderAccess(registry).authorize(request, null, user, granted::set);
        return granted.get();
    }

    private boolean anyProviderAccess(HttpServerRequest request, UserInfos user) {
        final AtomicReference<Boolean> granted = new AtomicReference<>();
        new AnyProviderAccess(registry).authorize(request, null, user, granted::set);
        return granted.get();
    }

    @Test
    public void eachProviderRequiresItsOwnRight() {
        final UserInfos nextcloudOnly = user("u1", "view");
        final UserInfos nuageOnly = user("u1", "nuage");

        assertEquals(true, providerAccess(request(HOST, "u1", null), nextcloudOnly));
        assertEquals(false, providerAccess(request(HOST, "u1", "nc-nuage"), nextcloudOnly));
        assertEquals(false, providerAccess(request(HOST, "u1", null), nuageOnly));
        assertEquals(true, providerAccess(request(HOST, "u1", "nc-nuage"), nuageOnly));
    }

    @Test
    public void userIdMustBeTheConnectedUser() {
        assertEquals(false, providerAccess(request(HOST, "u2", null), user("u1", "view")));
        assertEquals(false, providerAccess(request(HOST, "u1", null), null));
        // routes without :userid only check the right
        assertEquals(true, providerAccess(request(HOST, null, "nc-nuage"), user("u1", "nuage")));
    }

    @Test
    public void unknownProviderIsLetThroughForTheControllerToRender404() {
        assertEquals(true, providerAccess(request(HOST, "u1", "unknown"), user("u1")));
        assertEquals(true, providerAccess(request("other.example.fr", "u1", null), user("u1")));
    }

    @Test
    public void anyProviderAccessNeedsTheRightOfOneProviderOfTheHost() {
        assertEquals(true, anyProviderAccess(request(HOST, null, null), user("u1", "nuage")));
        assertEquals(true, anyProviderAccess(request(HOST, null, null), user("u1", "view")));
        assertEquals(false, anyProviderAccess(request(HOST, null, null), user("u1")));
        assertEquals(false, anyProviderAccess(request("ent-nuage-only.example.fr", null, null), user("u1", "view")));
        assertEquals(false, anyProviderAccess(request(HOST, null, null), null));
    }
}
