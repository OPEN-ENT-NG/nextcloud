-- Several Nextcloud providers per ENT host: a user has one session per provider.
-- Existing sessions belong to the historical provider of each host, whose identifier is 'default'.
ALTER TABLE nextcloud.user
    ADD COLUMN provider_id character varying(255) NOT NULL DEFAULT 'default';

ALTER TABLE nextcloud.user DROP CONSTRAINT user_pkey;
ALTER TABLE nextcloud.user ADD PRIMARY KEY (user_id, provider_id);

-- No default from now on: a query that forgets the provider must fail rather than write to 'default'.
ALTER TABLE nextcloud.user ALTER COLUMN provider_id DROP DEFAULT;

-- The primary key now starts with user_id.
DROP INDEX IF EXISTS nextcloud.idx_user_id;

-- Nextcloud login of the OAuth2 identity, used in WebDAV paths; it may differ from the ENT user identifier.
-- Until now it was stored in username, which the OAuth2 flow overwrote.
ALTER TABLE nextcloud.user
    ADD COLUMN oauth_user_id character varying(255);

UPDATE nextcloud.user
SET oauth_user_id = username
WHERE access_token IS NOT NULL;
