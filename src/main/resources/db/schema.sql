CREATE TABLE game_platform (
    id SERIAL PRIMARY KEY,
    platform_id INTEGER NOT NULL,
    platform VARCHAR(32) NOT NULL,
    CONSTRAINT uk_game_platform_platform_id UNIQUE (platform_id)
);

-- platform: game_platform.platform_id.
CREATE TABLE login_user (
    id BIGSERIAL PRIMARY KEY,
    platform INTEGER NOT NULL,
    -- 账号分配的游戏服 game_server.server_id：建账号时分配正式服，之后只手动改。审核包强制进非正式服，不看这个字段。
    server_id INTEGER,
    anchor_open_id VARCHAR(256) NOT NULL,
    -- 最近一次登录的直播间 id，每次登录覆盖。本地账号首次登录按 100000000000000000 + id 生成，之后沿用。
    room_id BIGINT,
    nickname VARCHAR(256) NOT NULL DEFAULT '',
    avatar_url TEXT NOT NULL DEFAULT '',
    login_ip VARCHAR(64) NOT NULL DEFAULT '',
    -- client_version, resource_version: versions of the last login.
    client_version VARCHAR(64) NOT NULL DEFAULT '',
    resource_version VARCHAR(64) NOT NULL DEFAULT '',
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_login_user_platform_anchor UNIQUE (platform, anchor_open_id)
);

-- One row per platform (platform_id: game_platform.platform_id).
-- review_client_version: a client whose version equals it goes to the review servers of that platform. NULL means no review build.
CREATE TABLE game_version (
    id SERIAL PRIMARY KEY,
    platform_id INTEGER NOT NULL,
    client_version VARCHAR(64) NOT NULL,
    resource_version VARCHAR(64) NOT NULL,
    review_client_version VARCHAR(64),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_game_version_platform_id UNIQUE (platform_id)
);

-- 客户端资源补丁。同平台同时只有一个上传或灰度中的补丁，发全量后其他生效的全部废弃。
-- active: true in effect, false discarded. status: 0 uploaded, 1 gray, 2 full (constants/PatchStatus).
CREATE TABLE client_patch (
    id SERIAL PRIMARY KEY,
    platform_id INTEGER NOT NULL,
    client_version VARCHAR(64) NOT NULL,
    resource_version VARCHAR(64) NOT NULL,
    url VARCHAR(512) NOT NULL,
    sha256 VARCHAR(64) NOT NULL,
    size BIGINT NOT NULL,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    status INTEGER NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT ck_client_patch_status CHECK (status IN (0, 1, 2))
);

-- Game servers login routes clients to: one online and one review server per platform.
-- id: auto-increment row key only. server_id: business number, assigned by hand; login identifies servers by server_id.
-- server_type: 1 online, 2 review (constants/ServerType). platform: game_platform.platform_id.
CREATE TABLE game_server (
    id BIGSERIAL PRIMARY KEY,
    server_id INTEGER NOT NULL,
    server_type INTEGER NOT NULL,
    platform INTEGER NOT NULL,
    host VARCHAR(256) NOT NULL,
    port INTEGER NOT NULL,
    -- These four fields are for admin operations only (SSH to ssh_host and run deploy_dir/bin/start.sh, stop.sh, or restart.sh); they are not sent in the client protocol.
    ssh_host VARCHAR(256) NOT NULL DEFAULT '',
    ssh_port INTEGER NOT NULL DEFAULT 22,
    ssh_user VARCHAR(64) NOT NULL DEFAULT '',
    deploy_dir VARCHAR(256) NOT NULL DEFAULT '',
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_game_server_server_id UNIQUE (server_id),
    CONSTRAINT ck_game_server_type CHECK (server_type IN (1, 2))
);
