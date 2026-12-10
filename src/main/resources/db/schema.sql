CREATE TABLE login_user (
    id BIGSERIAL PRIMARY KEY,
    platform VARCHAR(32) NOT NULL,
    account VARCHAR(128),
    app_id VARCHAR(128) NOT NULL,
    anchor_open_id VARCHAR(256) NOT NULL,
    nickname VARCHAR(256) NOT NULL DEFAULT '',
    avatar_url TEXT NOT NULL DEFAULT '',
    login_ip VARCHAR(64) NOT NULL DEFAULT '',
    -- game_server.server_id this user always logs in to (test accounts). NULL: routed by client version.
    server_id INTEGER,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_login_user_account UNIQUE (account),
    CONSTRAINT uk_login_user_platform_app_anchor UNIQUE (platform, app_id, anchor_open_id)
);
CREATE INDEX idx_login_user_server_id ON login_user (server_id) WHERE server_id IS NOT NULL;

-- One row per platform (login request field platform, lower case, e.g. douyin).
-- review_client_version: a client whose version equals it goes to the review servers of that platform. NULL means no review build.
CREATE TABLE game_version (
    id SERIAL PRIMARY KEY,
    platform VARCHAR(32) NOT NULL,
    client_version VARCHAR(64) NOT NULL,
    resource_version VARCHAR(64) NOT NULL,
    review_client_version VARCHAR(64),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_game_version_platform UNIQUE (platform)
);

-- Client resource patches (.pck), one row per patch. A patch brings the full package client_version to resource_version.
-- published = false: only offered to users bound to a review server. Publishing sets game_version.resource_version to it.
CREATE TABLE game_patch (
    id BIGSERIAL PRIMARY KEY,
    platform VARCHAR(32) NOT NULL,
    client_version VARCHAR(64) NOT NULL,
    resource_version VARCHAR(64) NOT NULL,
    url VARCHAR(512) NOT NULL,
    sha256 VARCHAR(64) NOT NULL,
    size BIGINT NOT NULL,
    published BOOLEAN NOT NULL DEFAULT FALSE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_game_patch_version UNIQUE (platform, client_version, resource_version)
);

-- Game servers login routes clients to: one online and one review server per platform.
-- id: auto-increment row key only. server_id: business number, assigned by hand; login identifies servers by server_id.
-- server_group: online or review.
CREATE TABLE game_server (
    id BIGSERIAL PRIMARY KEY,
    server_id INTEGER NOT NULL,
    server_group VARCHAR(16) NOT NULL,
    host VARCHAR(256) NOT NULL,
    port INTEGER NOT NULL,
    platform VARCHAR(32) NOT NULL,
    -- These four fields are for admin operations only (SSH to ssh_host and run deploy_dir/bin/start.sh, stop.sh, or restart.sh); they are not sent in the client protocol.
    ssh_host VARCHAR(256) NOT NULL DEFAULT '',
    ssh_port INTEGER NOT NULL DEFAULT 22,
    ssh_user VARCHAR(64) NOT NULL DEFAULT '',
    deploy_dir VARCHAR(256) NOT NULL DEFAULT '',
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_game_server_server_id UNIQUE (server_id),
    CONSTRAINT ck_game_server_group CHECK (server_group IN ('online', 'review'))
);
