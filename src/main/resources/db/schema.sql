CREATE TABLE login_user (
    id BIGSERIAL PRIMARY KEY,
    platform VARCHAR(32) NOT NULL,
    account VARCHAR(128),
    app_id VARCHAR(128) NOT NULL,
    anchor_open_id VARCHAR(256) NOT NULL,
    nickname VARCHAR(256) NOT NULL DEFAULT '',
    avatar_url TEXT NOT NULL DEFAULT '',
    login_ip VARCHAR(64) NOT NULL DEFAULT '',
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_login_user_account UNIQUE (account),
    CONSTRAINT uk_login_user_platform_app_anchor UNIQUE (platform, app_id, anchor_open_id)
);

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

-- Game servers login can route clients to. server_id is the id the game server sends in ServerHeartbeat.
-- server_group: online or review. Physical state (running, stopped, maintenance) lives only in login memory.
CREATE TABLE game_server (
    server_id INTEGER PRIMARY KEY,
    server_group VARCHAR(16) NOT NULL,
    host VARCHAR(256) NOT NULL,
    port INTEGER NOT NULL,
    platform VARCHAR(32) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT ck_game_server_group CHECK (server_group IN ('online', 'review'))
);

-- Upgrade an existing database (game_version keyed by app_id) to the tables above:
-- ALTER TABLE game_version ADD COLUMN platform VARCHAR(32);
-- UPDATE game_version SET platform = 'douyin';
-- ALTER TABLE game_version ALTER COLUMN platform SET NOT NULL;
-- ALTER TABLE game_version DROP COLUMN app_id;
-- ALTER TABLE game_version ADD CONSTRAINT uk_game_version_platform UNIQUE (platform);
-- ALTER TABLE game_version ADD COLUMN review_client_version VARCHAR(64);
-- then CREATE TABLE game_server as above.
