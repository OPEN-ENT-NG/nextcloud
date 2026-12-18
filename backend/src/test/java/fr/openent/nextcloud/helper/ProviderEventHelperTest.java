package fr.openent.nextcloud.helper;

import fr.openent.nextcloud.config.NextcloudConfig;
import io.vertx.core.http.HttpServerRequest;
import io.vertx.core.json.JsonObject;
import org.entcore.common.events.EventStore;
import org.junit.Before;
import org.junit.Test;
import org.mockito.Mockito;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

public class ProviderEventHelperTest {

    private static final NextcloudConfig HISTORICAL = new NextcloudConfig(new JsonObject());
    private static final NextcloudConfig NUAGE = new NextcloudConfig("nc-nuage", new JsonObject());

    private EventStore eventStore;
    private HttpServerRequest request;
    private ProviderEventHelper helper;

    @Before
    public void setUp() {
        eventStore = Mockito.mock(EventStore.class);
        request = Mockito.mock(HttpServerRequest.class);
        helper = new ProviderEventHelper(eventStore, "Nextcloud");
    }

    @Test
    public void moduleOfProvider() {
        assertNull(helper.moduleOf(HISTORICAL));
        assertEquals("Nextcloud-nc-nuage", helper.moduleOf(NUAGE));
    }

    @Test
    public void historicalProviderEventsAreUnchanged() {
        helper.onAccess(request, HISTORICAL);
        helper.onCreateResource(request, "document", HISTORICAL);

        Mockito.verify(eventStore).createAndStoreEvent("ACCESS", request);
        Mockito.verify(eventStore).createAndStoreEvent("CREATE", request, new JsonObject().put("resource-type", "document"));
        Mockito.verifyNoMoreInteractions(eventStore);
    }

    @Test
    public void otherProviderEventsOverrideTheModule() {
        helper.onAccess(request, NUAGE);
        helper.onCreateResource(request, "folder", NUAGE);

        Mockito.verify(eventStore).createAndStoreEvent("ACCESS", request,
                new JsonObject().put("override-module", "Nextcloud-nc-nuage"));
        Mockito.verify(eventStore).createAndStoreEvent("CREATE", request,
                new JsonObject().put("resource-type", "folder").put("override-module", "Nextcloud-nc-nuage"));
        Mockito.verifyNoMoreInteractions(eventStore);
    }

    @Test
    public void noAccessEventForMobileWebview() {
        Mockito.doReturn("mobile").when(request).getParam("xApp");

        helper.onAccess(request, NUAGE);

        Mockito.verifyZeroInteractions(eventStore);
    }
}
