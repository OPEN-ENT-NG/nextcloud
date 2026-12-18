package fr.openent.nextcloud.model;

import org.junit.Test;

import static org.junit.Assert.*;

public class OAuthStateTest {

    @Test
    public void cookieValueRoundTrip() {
        final OAuthState created = OAuthState.create("nc-nuage");

        final OAuthState parsed = OAuthState.fromCookieValue(created.toCookieValue());

        assertNotNull(parsed);
        assertEquals("nc-nuage", parsed.providerId());
        assertTrue(parsed.matches(created.state()));
    }

    @Test
    public void receivedStateMustMatch() {
        final OAuthState state = new OAuthState("abc", "default");

        assertFalse(state.matches("abd"));
        assertFalse(state.matches(null));
    }

    @Test
    public void malformedCookieValuesAreRejected() {
        assertNull(OAuthState.fromCookieValue(null));
        assertNull(OAuthState.fromCookieValue(""));
        // former format, without provider: a flow started before the deployment must be restarted
        assertNull(OAuthState.fromCookieValue("6f1c2b0e-8d7e-4a43-9a3e-2d4f6c1b9e10"));
        assertNull(OAuthState.fromCookieValue("|default"));
        assertNull(OAuthState.fromCookieValue("abc|"));
    }
}
