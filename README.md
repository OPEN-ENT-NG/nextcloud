# nextcloud

Online document space management service for ENT synchronized on different devices using Nextcloud service

# About

- Licence : [AGPL v3](http://www.gnu.org/licenses/agpl.txt) - Copyright Région Normandie, CGI
- Financer : Région Normandie, CGI
- Developer : CGI, Edifice
- Description : Online document space management service for ENT synchronized on different devices using Nextcloud service.

## Configuration

Specific configuration that must be seen :

<pre>
{
      ...
      "config": {
        ...
        "admin-credential" : {
            "username": "${adminNextcloudUsername}",
            "password": "${adminNextcloudPassword}"
        },
        "nextcloud-host": "${nextcloudHost}",
        "endpoint" : {
            "ocs-api": "${nextcloudOCSAPI}",
            "webdav-api": "${nextcloudWebdavAPI}"
        },
        "quota": "${nextcloudQuota}",
        "is-nextcloud-url-hidden": ${isNextcloudUrlHidden}
      }
}
</pre>

In your springboard, you must include these variables :

<pre>
adminNextcloudUsername=${String}
adminNextcloudPassword=${String}
nextcloudHost=${String}
nextcloudOCSAPI=${String}
nextcloudWebdavAPI=${String}
nextcloudQuota=${String}
isNextcloudUrlHidden=${Boolean} # true if you want to hide the nextcloud url on workspace

# ENDPOINT
nextcloudOCSAPI=/ocs/v1.php
nextcloudWebdavAPI=/remote.php/dav/files

# Misc
nextcloudQuota=2 GB
</pre>

### Several hosts and providers

`nextcloud-providers` configures Nextcloud per ENT host (the key is the request host). Each host entry is either
a single provider (same keys as above), or several providers:

<pre>
"nextcloud-providers": {
  "ent-a.example.fr": { "nextcloud-host": "...", "admin-credential": {...}, "endpoint": {...} },
  "ent-b.example.fr": {
    "default": "default",
    "providers": {
      "default":  { "label": "Documents synchronisés", "nextcloud-host": "...", "admin-credential": {...}, "endpoint": {...}, "oauth-client": {...} },
      "nc-nuage": { "label": "Nuage", "right": "nuage", "nextcloud-host": "...", "endpoint": {...}, "oauth-client": {...} }
    }
  }
}
</pre>

- `default` names the default provider; it is optional and defaults to `"default"`.
- A single-provider configuration (flat or per host) gets the identifier `default`.
- Provider identifiers are stored with the users' sessions: **never rename one**. The historical provider of a host must keep the identifier `default`.
- A provider supports accounts provisioning (password mode) when `admin-credential` is set, and OAuth2 when `oauth-client.client-id` is set. Both can be set on the same provider.
- The module refuses to start when a host's `default` is not one of its providers, or when `providers` is empty.
- HTTP routes take an optional `provider` query parameter (e.g. `/nextcloud/files/user/:userid?provider=nc-nuage`);
  without it, the host's default provider is used. An unknown provider, or one of another host, answers
  `404 {"error": "nextcloud.provider.unknown"}`.
- A user has one session per provider, created on first access to each provider.
- OAuth2: `GET /nextcloud/user/oauth2/init?provider=<id>` starts the flow for a provider (`400` if it has no
  `oauth-client`). The single callback `/nextcloud/user/oauth2/client` finds the provider back from a signed cookie,
  so every OAuth2 client of a host declares the same `oauth-redirect-uri`. On success the popup sends
  `{"type": "nextcloud-connected", "providerId": "<id>"}` to its opener.
  `GET /nextcloud/user/:userid/oauth2/status?provider=<id>` tells whether the user is connected to a provider.
  `DELETE /nextcloud/user/:userid/oauth2?provider=<id>` unlinks the account: the OAuth2 tokens stored for this
  provider are removed (the app password of a provisioned account, if any, is kept). The token is not revoked on
  Nextcloud's side; the user can revoke the access in their Nextcloud security settings.
- File routes answer `401 {"error": "nextcloud.session.missing"}` when the user has no usable session on the provider:
  no app password and no valid OAuth2 token (account not linked yet, or refresh token revoked). The client should
  then offer to (re)link the account. An expired access token is refreshed transparently; when Nextcloud refuses the
  refresh, the tokens are removed.
- Documents `path` are relative to the user's root (`/Documents/a.txt`, `/trash/a.txt.d1700000000` in the trash bin),
  not WebDAV hrefs: the user's Nextcloud login, which differs from the ENT user id with OAuth2, never has to be known
  by clients. They are kept URL-encoded.
- `GET /nextcloud/user/:userid` (user info and quota) uses the admin account when the provider has one, otherwise
  the user's own session (OCS `/cloud/user`), answering `401 nextcloud.session.missing` without one.
- Statistics: ACCESS and CREATE events of the historical provider keep the module `Nextcloud`; those of another
  provider use the module `Nextcloud-<providerId>` (e.g. `Nextcloud-nc-nuage`), through the `override-module`
  attribute.
- When ENT users are deleted, their Nextcloud sessions are removed on every provider (`nextcloud.user` rows). Their
  Nextcloud accounts and files are not deleted on the Nextcloud servers.
- When duplicate ENT users are merged, the OAuth2 links of the disappearing user go to the kept user (unless it already
  has a session on that provider), and the other sessions of the disappearing user are removed. In password mode, the
  disappearing user's Nextcloud account (login = its ENT id) is not reachable from the kept user.
- `label` (optional, at the provider level) is the display name of the provider's root folder in the ENT workspace.
  `GET /nextcloud/config/providers` lists the providers of the request host:
  `{"data": [{"id", "label", "isDefault", "supportsPassword", "supportsOAuth"}]}`, restricted to the providers the user holds the right of.
- `right` (optional, at the provider level) is the workflow right a user needs to use the provider: `view` (the Nextcloud
  right, default) or `nuage` (the Nuage right, declared by `NextcloudController|nuage`). Any other value stops the module
  at startup. Every route targeting a provider (files, user info, OAuth init/callback/status, `/config/url`,
  `/config/isNextcloudUrlHidden`, `provide/token`) checks the right of that provider, so a user holding only the Nuage
  right can use Nuage but not the historical Nextcloud, and the reverse. `/config/providers` needs the right of one
  provider of the host. Unlinking an OAuth account (`DELETE /user/:userid/oauth2`) only checks the owner, so that a user
  whose right was withdrawn can still revoke their tokens. The event bus `copyFromStorage` action does not check rights:
  its caller (workspace) is trusted.

## Console Nextcloud (desktop)

The route to retrieve the Nextcloud desktop client configuration (within the intranet) is protected by a workflow permission. To access it from outside, and especially from the client, a connector must be created in the intranet:

- URL: `https://plateforme.fr/nextcloud/desktop/config`
- clientId: `nextcloudDesktopAdmin`
- scope: `fr.openent.nextcloud.controller.NextcloudDesktopController|getConfig`
- secret code: `<password>`

Once the connector is created, you should be able to test with the following curl request:

```
curl -u nextcloudDesktopAdmin:\<password> -X GET https://plateforme.fr/nextcloud/desktop/config
```

## Usage (workspace module only)

Call sniplet workspace-nextcloud-tree where nextcloud front logical
will be called to use synchronized documents :

```
<sniplet template="nextcloud-folder/workspace-nextcloud-folder" application="nextcloud"></sniplet>
```

You also need to add **_"enable-nextcloud": true_** in ent-core.json, under workspace service :

<pre>
[workspace config]
{
    ...
    "name": "org.entcore~workspace~...",
    "config": {
        ...
        "enable-nextcloud": true,
        ...
    }
    ...
}
</pre>

## Event bus API (other ENT modules)

Address `fr.openent.nextcloud`, action `copyFromStorage`: copy files of the ENT storage into the Nextcloud of a user.
The files stay in the ENT storage. **The calling module must check that the user can access these files**
(Nextcloud cannot know the rights of another module's resources) and that the user has the Nextcloud `view` right.

```json
{
  "action": "copyFromStorage",
  "userId": "<ENT user id, owner of the destination Nextcloud>",
  "host": "<request host, key of the Nextcloud configuration>",
  "providerId": "<optional, Nextcloud provider of the host; its default provider when absent>",
  "path": "/Documents/Casier/",
  "files": [
    { "fileId": "<ENT storage file id>", "metadata": { "filename": "report.pdf", "content-type": "application/pdf", "size": 1024 } }
  ]
}
```

- `providerId` is optional; an unknown provider fails with `404` `nextcloud.provider.unknown`.
- `path` is optional (Nextcloud root by default). A file whose name already exists is renamed `name (1).ext`.
- Reply: `{ "status": "ok", "data": [{ "fileId", "name", "status": "ok" | "ko", "error"? }] }`, one entry per file.
- Failures: `400` invalid message, `401` `nextcloud.session.missing` when the user has never connected to Nextcloud
  (the front must offer the OAuth2 login), `500` otherwise.
- Files are uploaded one after the other: use a send timeout longer than the default 30s for large selections.

Example: Rack, `POST /rack/copy/nextcloud`.

# Documentation API

- [OCS](https://docs.nextcloud.com/server/latest/developer_manual/client_apis/OCS/ocs-api-overview.html)
- [Webdav](https://docs.nextcloud.com/server/latest/developer_manual/client_apis/WebDAV/basic.html#)

# SSO

### Installation

- Must use `SSO & SAML Authentication` plugin on Nextcloud [Guidelines](https://apps.nextcloud.com/apps/user_saml)
- Must inject trigger SQL (see SQL script part) in order to propagate user saml within oc_user

## SQL trigger injection

The reason we have to use trigger injection is because nextcloud has 2 distinct table : "oc_users" and "oc_user_saml_users"

- "oc_users" occurs when you generate a user from nextcloud
- "oc_user_saml_users" occurs when you generate a user with nextcloud's SSO

If you log into the application via SSO FIRSTLY, you will generate a user in user_saml.
Problem is, ENT through nextcloud can only read "oc_users" within webdav protocol
To resolve this issues, we have to "duplicate" the user data oc_users and user_saml

**You need to use "_nextcloud_" in order to access and interact tables in database**

### postgresql

```sql
# propagate user (duplicate user saml into oc_user)

CREATE OR REPLACE FUNCTION propagate_user() RETURNS TRIGGER AS
$BODY$
BEGIN
    INSERT into oc_users(uid, displayname, uid_lower)
    VALUES (NEW.uid, NEW.displayname, NEW.uid);
    RETURN NEW;
END
$BODY$
    LANGUAGE plpgsql;

CREATE TRIGGER propagate_user
    AFTER INSERT
    ON oc_user_saml_users
    FOR EACH ROW
EXECUTE PROCEDURE propagate_user();


# delete propagate user (if user saml deleted, then the duplicated user "oc_users" shall be deleted too)

CREATE OR REPLACE FUNCTION delete_propagate_user() RETURNS TRIGGER AS
$BODY$
BEGIN
    DELETE FROM oc_users WHERE uid = OLD.uid;
    RETURN OLD;
END
$BODY$
    LANGUAGE plpgsql;

CREATE TRIGGER delete_propagate_user
    AFTER DELETE
    ON oc_user_saml_users
    FOR EACH ROW
EXECUTE PROCEDURE delete_propagate_user();

```

Check its creation (trigger and function)

```postgresql
# trigger
SELECT * FROM information_schema.triggers WHERE trigger_name = 'propagate_user';

# function
SELECT routine_name FROM information_schema.routines WHERE routine_type = 'FUNCTION' AND routine_name = 'propagate_user';

# also workss for delete_propagate_user trigger/function
```

Drop its triggers/functions

```postgresql
# trigger
DROP TRIGGER propagate_user ON oc_user_saml_users;

# function
DROP function propagate_user(); # must delete trigger first since it depends on it

# also works for delete_propagate_user trigger/function
```

You can check the document for accessing your database :

- [Database configuration](https://docs.nextcloud.com/server/latest/admin_manual/configuration_database/linux_database_configuration.html)
