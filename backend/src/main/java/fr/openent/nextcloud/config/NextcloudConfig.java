package fr.openent.nextcloud.config;

import fr.openent.nextcloud.core.constants.Field;
import fr.openent.nextcloud.core.constants.WorkflowRight;
import io.vertx.core.json.JsonObject;

public class NextcloudConfig {
    // Nextcloud's standard endpoints, also the defaults of the deployment template
    public static final String DEFAULT_OCS_ENDPOINT = "/ocs/v1.php";
    public static final String DEFAULT_WEBDAV_ENDPOINT = "/remote.php/dav/files";

    private final String id;
    private final String label;
    private final String right;
    private final String host;
    private final String username;
    private final String password;
    private final String ocsEndpoint;
    private final String webdavEndpoint;
    private final String quota;
    private final Boolean isNextcloudUrlHidden;
    private final String oauthHost;
    private final String oauthClientId;
    private final String oauthClientSecret;
    private final String oauthRedirectUri;

    /**
     * Build the configuration of the historical provider, identified by {@link NextcloudProviderRegistry#DEFAULT_PROVIDER_ID}.
     *
     * @param config provider configuration
     */
    public NextcloudConfig(JsonObject config) {
        this(NextcloudProviderRegistry.DEFAULT_PROVIDER_ID, config);
    }

    /**
     * @param id     provider identifier, persisted alongside user sessions: it must never be renamed
     * @param config provider configuration
     */
    public NextcloudConfig(String id, JsonObject config) {
        this.id = id;
        this.label = config.getString(Field.LABEL, null);
        this.right = config.getString(Field.RIGHT, WorkflowRight.VIEW);
        this.host = config.getString(Field.NEXTCLOUDHOST, null);
        this.username = config.getJsonObject(Field.ADMINCREDENTIAL, new JsonObject()).getString(Field.USERNAME, null);
        this.password = config.getJsonObject(Field.ADMINCREDENTIAL, new JsonObject()).getString(Field.PASSWORD, null);
        this.ocsEndpoint = config.getJsonObject(Field.ENDPOINT, new JsonObject()).getString(Field.OCS_ENDPOINT_API, DEFAULT_OCS_ENDPOINT);
        this.webdavEndpoint = config.getJsonObject(Field.ENDPOINT, new JsonObject()).getString(Field.WEBDAV_ENDPOINT_API, DEFAULT_WEBDAV_ENDPOINT);
        this.quota = config.getString(Field.QUOTA, "2 GB");
        this.isNextcloudUrlHidden = config.getBoolean(Field.KEBAB_IS_NEXTCLOUD_URL_HIDDEN, false);
        // OAuth2 routes may need a different base than WebDAV/OCS (e.g. "/index.php" without pretty URLs)
        this.oauthHost = config.getJsonObject(Field.OAUTH_CLIENT, new JsonObject()).getString(Field.HOST, this.host);
        this.oauthClientId = config.getJsonObject(Field.OAUTH_CLIENT, new JsonObject()).getString(Field.KEBAB_CLIENT_ID, null);
        this.oauthClientSecret = config.getJsonObject(Field.OAUTH_CLIENT, new JsonObject()).getString(Field.KEBAB_CLIENT_SECRET, null);
        this.oauthRedirectUri = config.getJsonObject(Field.OAUTH_CLIENT, new JsonObject()).getString(Field.KEBAB_OAUTH_REDIRECT_URI, null);
    }

    public String id() { return this.id; }

    public String label() { return this.label; }

    /**
     * @return the workflow right (action display name) a user needs to use this provider:
     * {@link WorkflowRight#VIEW} (Nextcloud right) unless configured otherwise
     */
    public String right() { return this.right; }

    /**
     * @return true if a technical admin account is configured, allowing per-user accounts provisioning (password mode)
     */
    public boolean supportsPassword() {
        return isNotBlank(this.username) && isNotBlank(this.password);
    }

    /**
     * @return true if an OAuth2 client is configured, allowing users to connect with their own Nextcloud identity
     */
    public boolean supportsOAuth() {
        return isNotBlank(this.oauthClientId);
    }

    private static boolean isNotBlank(String value) {
        return value != null && !value.trim().isEmpty();
    }

    public String host() {
        return this.host;
    }

    public String username() { return this.username; }

    public String password() { return this.password; }

    public String ocsEndpoint() { return this.ocsEndpoint; }

    public String webdavEndpoint() { return this.webdavEndpoint; }

    public String quota() { return this.quota; }

    public Boolean isNextcloudUrlHidden() { return this.isNextcloudUrlHidden; }

    public String oauthHost() { return this.oauthHost; }

    public String oauthClientId() { return this.oauthClientId; }

    public String oauthClientSecret() { return this.oauthClientSecret; }

    public String oauthRedirectUri() { return this.oauthRedirectUri; }
}
