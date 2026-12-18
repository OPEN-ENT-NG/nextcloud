package fr.openent.nextcloud.config;

import io.vertx.core.json.JsonObject;
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.*;

public class NextcloudProviderRegistryTest {

    private static JsonObject passwordProvider(String nextcloudHost) {
        return new JsonObject()
                .put("nextcloud-host", nextcloudHost)
                .put("admin-credential", new JsonObject().put("username", "ncadmin").put("password", "secret"))
                .put("endpoint", new JsonObject().put("ocs-api", "/ocs/v1.php").put("webdav-api", "/remote.php/dav/files"));
    }

    private static JsonObject oauthProvider(String nextcloudHost) {
        return new JsonObject()
                .put("nextcloud-host", nextcloudHost)
                .put("label", "Nuage")
                .put("oauth-client", new JsonObject()
                        .put("client-id", "id")
                        .put("client-secret", "secret")
                        .put("oauth-redirect-uri", "https://ent.example.fr/nextcloud/user/oauth2/client"));
    }

    @Test
    public void flatFormatGivesDefaultProviderOnModuleHost() {
        final JsonObject config = passwordProvider("https://nc.example.fr/").put("host", "https://ent.example.fr");

        final NextcloudProviderRegistry registry = NextcloudProviderRegistry.fromConfig(config);

        final NextcloudConfig provider = registry.defaultProvider("ent.example.fr");
        assertNotNull(provider);
        assertEquals(NextcloudProviderRegistry.DEFAULT_PROVIDER_ID, provider.id());
        assertEquals("https://nc.example.fr/", provider.host());
    }

    @Test
    public void perHostFormatGivesOneDefaultProviderPerHost() {
        final JsonObject config = new JsonObject().put("nextcloud-providers", new JsonObject()
                .put("ent-a.example.fr", passwordProvider("https://nc-a.example.fr/").mergeIn(oauthProvider("https://nc-a.example.fr/")))
                .put("ent-b.example.fr", passwordProvider("https://nc-b.example.fr/")));

        final NextcloudProviderRegistry registry = NextcloudProviderRegistry.fromConfig(config);

        final NextcloudConfig providerA = registry.defaultProvider("ent-a.example.fr");
        assertEquals(NextcloudProviderRegistry.DEFAULT_PROVIDER_ID, providerA.id());
        assertEquals("https://nc-a.example.fr/", providerA.host());
        assertTrue(providerA.supportsPassword());
        assertTrue(providerA.supportsOAuth());

        final NextcloudConfig providerB = registry.defaultProvider("ent-b.example.fr");
        assertEquals("https://nc-b.example.fr/", providerB.host());
        assertTrue(providerB.supportsPassword());
        assertFalse(providerB.supportsOAuth());
    }

    @Test
    public void multiProviderFormatResolvesEachProvider() {
        final JsonObject config = new JsonObject().put("nextcloud-providers", new JsonObject()
                .put("ent.example.fr", new JsonObject()
                        .put("default", "default")
                        .put("providers", new JsonObject()
                                .put("default", passwordProvider("https://nc-ent.example.fr/"))
                                .put("nc-nuage", oauthProvider("https://nuage.example.fr/")))));

        final NextcloudProviderRegistry registry = NextcloudProviderRegistry.fromConfig(config);

        assertEquals("https://nc-ent.example.fr/", registry.resolve("ent.example.fr", null).get().host());
        assertEquals("https://nc-ent.example.fr/", registry.resolve("ent.example.fr", " ").get().host());
        final NextcloudConfig nuage = registry.resolve("ent.example.fr", "nc-nuage").get();
        assertEquals("nc-nuage", nuage.id());
        assertEquals("Nuage", nuage.label());
        assertFalse(nuage.supportsPassword());
        assertTrue(nuage.supportsOAuth());

        final List<NextcloudConfig> providers = registry.providers("ent.example.fr").get().list();
        assertEquals(2, providers.size());
        assertEquals("default", providers.get(0).id());
        assertEquals("nc-nuage", providers.get(1).id());
    }

    @Test
    public void defaultKeyIsOptionalWhenAProviderIsNamedDefault() {
        final JsonObject config = new JsonObject().put("nextcloud-providers", new JsonObject()
                .put("ent.example.fr", new JsonObject().put("providers", new JsonObject()
                        .put("nc-nuage", oauthProvider("https://nuage.example.fr/"))
                        .put("default", passwordProvider("https://nc-ent.example.fr/")))));

        final NextcloudProviderRegistry registry = NextcloudProviderRegistry.fromConfig(config);

        assertEquals("default", registry.defaultProvider("ent.example.fr").id());
    }

    @Test
    public void unknownHostOrProviderResolvesToEmpty() {
        final JsonObject config = new JsonObject().put("nextcloud-providers", new JsonObject()
                .put("ent-a.example.fr", new JsonObject().put("providers", new JsonObject()
                        .put("default", passwordProvider("https://nc-a.example.fr/"))
                        .put("nc-nuage", oauthProvider("https://nuage.example.fr/"))))
                .put("ent-b.example.fr", passwordProvider("https://nc-b.example.fr/")));

        final NextcloudProviderRegistry registry = NextcloudProviderRegistry.fromConfig(config);

        assertFalse(registry.resolve("unknown.example.fr", null).isPresent());
        assertNull(registry.defaultProvider("unknown.example.fr"));
        assertFalse(registry.resolve("ent-a.example.fr", "unknown").isPresent());
        // a provider of another host must not be reachable
        assertFalse(registry.resolve("ent-b.example.fr", "nc-nuage").isPresent());
    }

    @Test(expected = IllegalArgumentException.class)
    public void defaultProviderMustExist() {
        NextcloudProviderRegistry.fromConfig(new JsonObject().put("nextcloud-providers", new JsonObject()
                .put("ent.example.fr", new JsonObject()
                        .put("default", "nc-ent")
                        .put("providers", new JsonObject().put("nc-nuage", oauthProvider("https://nuage.example.fr/"))))));
    }

    @Test(expected = IllegalArgumentException.class)
    public void providersMustNotBeEmpty() {
        NextcloudProviderRegistry.fromConfig(new JsonObject().put("nextcloud-providers", new JsonObject()
                .put("ent.example.fr", new JsonObject().put("providers", new JsonObject()))));
    }

    @Test(expected = IllegalArgumentException.class)
    public void providerMustBeAnObject() {
        NextcloudProviderRegistry.fromConfig(new JsonObject().put("nextcloud-providers", new JsonObject()
                .put("ent.example.fr", new JsonObject().put("providers", new JsonObject().put("default", "oops")))));
    }

    @Test(expected = IllegalArgumentException.class)
    public void flatFormatRequiresModuleHost() {
        NextcloudProviderRegistry.fromConfig(passwordProvider("https://nc.example.fr/"));
    }

    @Test
    public void blankCredentialsAreNotCapabilities() {
        final NextcloudConfig provider = new NextcloudConfig(new JsonObject()
                .put("admin-credential", new JsonObject().put("username", "ncadmin").put("password", ""))
                .put("oauth-client", new JsonObject().put("client-id", "")));

        assertFalse(provider.supportsPassword());
        assertFalse(provider.supportsOAuth());
    }

    @Test
    public void providerRightDefaultsToNextcloudRight() {
        final JsonObject config = new JsonObject().put("nextcloud-providers", new JsonObject()
                .put("ent.example.fr", new JsonObject().put("providers", new JsonObject()
                        .put("default", passwordProvider("https://nc.example.fr/"))
                        .put("nc-nuage", oauthProvider("https://nuage.example.fr/").put("right", "nuage")))));

        final NextcloudProviderRegistry registry = NextcloudProviderRegistry.fromConfig(config);

        assertEquals("view", registry.resolve("ent.example.fr", "default").get().right());
        assertEquals("nuage", registry.resolve("ent.example.fr", "nc-nuage").get().right());
    }

    @Test(expected = IllegalArgumentException.class)
    public void unknownProviderRightIsRejected() {
        final JsonObject config = new JsonObject().put("nextcloud-providers", new JsonObject()
                .put("ent.example.fr", oauthProvider("https://nuage.example.fr/").put("right", "nuages")));

        NextcloudProviderRegistry.fromConfig(config);
    }
}
