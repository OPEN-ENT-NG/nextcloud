package fr.openent.nextcloud.core.exceptions;

/**
 * The user has no usable session on a Nextcloud provider: no app password and no valid OAuth2 token.
 * For an OAuth2 provider, the user has to link their account (again).
 */
public class SessionMissingException extends RuntimeException {
    public static final String CODE = "nextcloud.session.missing";

    public SessionMissingException(String providerId) {
        super(CODE + " (provider " + providerId + ")");
    }
}
