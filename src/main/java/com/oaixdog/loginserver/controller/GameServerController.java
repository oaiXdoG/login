package com.oaixdog.loginserver.controller;

import com.oaixdog.loginserver.entity.GameServer;
import com.oaixdog.loginserver.entity.GameVersion;
import com.oaixdog.loginserver.service.GameServerService;
import com.oaixdog.loginserver.service.VersionService;
import com.oaixdog.loginserver.pojo.GamePlatform;
import com.oaixdog.protocol.login.GamePlatformInfo;
import com.oaixdog.protocol.login.GamePlatformList;
import com.oaixdog.protocol.login.GamePlatformListResult;
import com.oaixdog.protocol.login.GameServerInfo;
import com.oaixdog.protocol.login.GameServerList;
import com.oaixdog.protocol.login.GameServerRemove;
import com.oaixdog.protocol.login.GameServerSave;
import com.oaixdog.protocol.login.GameServerListResult;
import com.oaixdog.protocol.login.GameVersionInfo;
import com.oaixdog.protocol.login.GameVersionList;
import com.oaixdog.protocol.login.GameVersionListResult;
import com.oaixdog.protocol.login.GameVersionSave;
import com.zfoo.net.NetContext;
import com.zfoo.net.anno.PacketReceiver;
import com.zfoo.net.packet.common.Message;
import com.zfoo.net.router.attachment.SignalAttachment;
import com.zfoo.net.session.Session;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * RPC entry of the login module (com.oaixdog.protocol.login): server list and server/version management from admin.
 */
@Component
@RequiredArgsConstructor
public class GameServerController {

    private static final Logger log = LoggerFactory.getLogger(GameServerController.class);

    private final GameServerService gameServerService;
    private final VersionService versionService;

    @PacketReceiver
    public void atGameServerList(Session session, GameServerList request, SignalAttachment attachment) {
        List<GameServerInfo> servers = new ArrayList<>();
        for (GameServer gameServer : gameServerService.listGameServers()) {
            GameServerInfo info = new GameServerInfo();
            info.setServerId(gameServer.getServerId());
            info.setServerGroup(gameServer.getServerGroup());
            info.setHost(gameServer.getHost());
            info.setPort(gameServer.getPort() == null ? 0 : gameServer.getPort());
            info.setPlatform(gameServer.getPlatform());
            info.setSshHost(gameServer.getSshHost() == null ? "" : gameServer.getSshHost());
            info.setSshPort(gameServer.getSshPort() == null ? 0 : gameServer.getSshPort());
            info.setSshUser(gameServer.getSshUser() == null ? "" : gameServer.getSshUser());
            info.setDeployDir(gameServer.getDeployDir() == null ? "" : gameServer.getDeployDir());
            servers.add(info);
        }
        GameServerListResult result = new GameServerListResult();
        result.setCode(1);
        result.setMessage("");
        result.setServers(servers);
        reply(session, result, attachment);
    }

    @PacketReceiver
    public void atGamePlatformList(Session session, GamePlatformList request, SignalAttachment attachment) {
        List<GamePlatformInfo> platforms = new ArrayList<>();
        for (GamePlatform platform : GamePlatform.values()) {
            GamePlatformInfo info = new GamePlatformInfo();
            info.setCode(platform.getCode());
            info.setName(platform.getDisplayName());
            platforms.add(info);
        }
        GamePlatformListResult result = new GamePlatformListResult();
        result.setCode(1);
        result.setMessage("");
        result.setPlatforms(platforms);
        reply(session, result, attachment);
    }

    @PacketReceiver
    public void atGameVersionList(Session session, GameVersionList request, SignalAttachment attachment) {
        List<GameVersionInfo> versions = new ArrayList<>();
        for (GameVersion gameVersion : versionService.listGameVersions()) {
            versions.add(toInfo(gameVersion));
        }
        GameVersionListResult result = new GameVersionListResult();
        result.setCode(1);
        result.setMessage("");
        result.setVersions(versions);
        reply(session, result, attachment);
    }

    @PacketReceiver
    public void atGameVersionSave(Session session, GameVersionSave request, SignalAttachment attachment) {
        GameVersionInfo version = request.getVersion();
        if (version == null) {
            reply(session, Message.valueError("version is required"), attachment);
            return;
        }
        try {
            versionService.saveGameVersion(version.getPlatform(), version.getClientVersion(), version.getResourceVersion(), version.getReviewClientVersion(),
                    version.getPatchUrl(), version.getPatchSha256(), version.getPatchSize());
            log.info("game version saved, platform={}, clientVersion={}, resourceVersion={}, reviewClientVersion={}, patchUrl={}",
                    version.getPlatform(), version.getClientVersion(), version.getResourceVersion(), version.getReviewClientVersion(), version.getPatchUrl());
            reply(session, Message.valueSuccess(""), attachment);
        } catch (IllegalArgumentException exception) {
            reply(session, Message.valueError(exception.getMessage()), attachment);
        } catch (RuntimeException exception) {
            log.error("failed to save game version", exception);
            reply(session, Message.valueError("save failed: " + exception.getMessage()), attachment);
        }
    }

    @PacketReceiver
    public void atGameServerSave(Session session, GameServerSave request, SignalAttachment attachment) {
        GameServerInfo server = request.getServer();
        if (server == null) {
            reply(session, Message.valueError("server is required"), attachment);
            return;
        }
        try {
            gameServerService.saveGameServer(server.getServerId(), server.getServerGroup(), server.getHost(), server.getPort(), server.getPlatform(),
                    server.getSshHost(), server.getSshPort(), server.getSshUser(), server.getDeployDir());
            log.info("game server saved, serverId={}, serverGroup={}, host={}, port={}, platform={}, sshHost={}, sshPort={}, sshUser={}, deployDir={}",
                    server.getServerId(), server.getServerGroup(), server.getHost(), server.getPort(), server.getPlatform(),
                    server.getSshHost(), server.getSshPort(), server.getSshUser(), server.getDeployDir());
            reply(session, Message.valueSuccess(""), attachment);
        } catch (IllegalArgumentException exception) {
            reply(session, Message.valueError(exception.getMessage()), attachment);
        } catch (RuntimeException exception) {
            log.error("failed to save game server", exception);
            reply(session, Message.valueError("save failed: " + exception.getMessage()), attachment);
        }
    }

    @PacketReceiver
    public void atGameServerRemove(Session session, GameServerRemove request, SignalAttachment attachment) {
        try {
            gameServerService.removeGameServer(request.getServerId());
            log.info("game server removed, serverId={}", request.getServerId());
            reply(session, Message.valueSuccess(""), attachment);
        } catch (IllegalArgumentException exception) {
            reply(session, Message.valueError(exception.getMessage()), attachment);
        } catch (RuntimeException exception) {
            log.error("failed to remove game server", exception);
            reply(session, Message.valueError("remove failed: " + exception.getMessage()), attachment);
        }
    }

    private static GameVersionInfo toInfo(GameVersion gameVersion) {
        GameVersionInfo info = new GameVersionInfo();
        info.setPlatform(gameVersion.getPlatform());
        info.setClientVersion(gameVersion.getClientVersion());
        info.setResourceVersion(gameVersion.getResourceVersion());
        info.setReviewClientVersion(gameVersion.getReviewClientVersion() == null ? "" : gameVersion.getReviewClientVersion());
        info.setPatchUrl(gameVersion.getPatchUrl() == null ? "" : gameVersion.getPatchUrl());
        info.setPatchSha256(gameVersion.getPatchSha256() == null ? "" : gameVersion.getPatchSha256());
        info.setPatchSize(gameVersion.getPatchSize());
        return info;
    }

    private static void reply(Session session, Object packet, SignalAttachment attachment) {
        NetContext.getRouter().send(session, packet, attachment);
    }
}
