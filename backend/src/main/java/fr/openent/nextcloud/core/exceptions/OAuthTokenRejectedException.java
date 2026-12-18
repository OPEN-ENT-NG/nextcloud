package fr.openent.nextcloud.core.exceptions;

/**
 * Nextcloud's OAuth2 token endpoint refused a grant (HTTP 400 or 401), e.g. a revoked or already used refresh token.
 * Unlike a network or server error, retrying with the same grant will not succeed.
 */
public class OAuthTokenRejectedException extends RuntimeException {
    public OAuthTokenRejectedException(int statusCode, String statusMessage) {
        super("OAuth2 grant rejected by Nextcloud: " + statusCode + " " + statusMessage);
    }
}
