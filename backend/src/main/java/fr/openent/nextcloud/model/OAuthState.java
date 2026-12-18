package fr.openent.nextcloud.model;

import java.util.UUID;

/**
 * State of an OAuth2 authorization flow, kept server side in a signed cookie between the authorization request and
 * the callback. Only {@link #state()} is sent to Nextcloud; the provider is read back from the cookie, never from the
 * callback query, so that it cannot be tampered with.
 */
public class OAuthState {
    private static final String SEPARATOR = "|";

    private final String state;
    private final String providerId;

    public OAuthState(String state, String providerId) {
        this.state = state;
        this.providerId = providerId;
    }

    /**
     * @param providerId provider the flow is started for
     * @return a new flow state with a random state value
     */
    public static OAuthState create(String providerId) {
        return new OAuthState(UUID.randomUUID().toString(), providerId);
    }

    /**
     * @param cookieValue value of the state cookie, as produced by {@link #toCookieValue()}
     * @return the flow state, or null if the value is missing or malformed
     */
    public static OAuthState fromCookieValue(String cookieValue) {
        if (cookieValue == null) {
            return null;
        }
        final int separatorIndex = cookieValue.indexOf(SEPARATOR);
        if (separatorIndex <= 0 || separatorIndex == cookieValue.length() - 1) {
            return null;
        }
        return new OAuthState(cookieValue.substring(0, separatorIndex), cookieValue.substring(separatorIndex + 1));
    }

    public String toCookieValue() {
        return this.state + SEPARATOR + this.providerId;
    }

    /**
     * @param receivedState state returned by Nextcloud on the callback
     * @return true if it is the state of this flow
     */
    public boolean matches(String receivedState) {
        return this.state.equals(receivedState);
    }

    public String state() {
        return this.state;
    }

    public String providerId() {
        return this.providerId;
    }
}
