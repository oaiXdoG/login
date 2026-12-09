package com.oaixdog.loginserver.controller;

import com.oaixdog.loginserver.entity.GameServer;
import com.oaixdog.loginserver.entity.GameVersion;
import com.oaixdog.loginserver.service.GameServerService;
import com.oaixdog.loginserver.service.VersionService;
import com.oaixdog.protocol.login.GameServerInfo;
import com.oaixdog.protocol.login.GameServerList;
import com.oaixdog.protocol.login.GameServerListResult;
import com.oaixdog.protocol.login.GameServerMaintenance;
import com.oaixdog.protocol.login.GameVersionInfo;
import com.oaixdog.protocol.login.GameVersionList;
import com.oaixdog.protocol.login.GameVersionListResult;
import com.oaixdog.protocol.login.GameVersionSave;
import com.oaixdog.protocol.login.ServerHeartbeat;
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
 * RPC entry of the login module (com.oaixdog.protocol.login): heartbeats from game servers, and server / version management from admin.
 */
@Component
@RequiredArgsConstructor
public class GameServerController {

    private static final Logger log = LoggerFactory.getLogger(GameServerController.class);

    private final GameServerService gameServerService;
    private final VersionService versionService;

    /** No reply. An unknown serverId (not in game_server) is logged and ignored. */
    @PacketReceiver
    public void atServerHeartbeat(Session session, ServerHeartbeat heartbeat) {
        if (!gameServerService.heartbeat(heartbeat.getServerId())) {
            log.warn("heartbeat from unknown game server, serverId={}", heartbeat.getServerId());
        }
    }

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
            info.setStatus(gameServerService.status(gameServer.getServerId()).value());
            servers.add(info);
        }
        GameServerListResult result = new GameServerListResult();
        result.setCode(1);
        result.setMessage("");
        result.setServers(servers);
        reply(session, result, attachment);
    }

    @PacketReceiver
    public void atGameServerMaintenance(Session session, GameServerMaintenance request, SignalAttachment attachment) {
        if (!gameServerService.setMaintenance(request.getServerId(), request.isMaintenance())) {
            reply(session, Message.valueError("game server not found, serverId=" + request.getServerId()), attachment);
            return;
        }
        log.info("game server maintenance changed, serverId={}, maintenance={}", request.getServerId(), request.isMaintenance());
        reply(session, Message.valueSuccess(""), attachment);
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
            versionService.saveGameVersion(version.getPlatform(), version.getClientVersion(), version.getResourceVersion(), version.getReviewClientVersion());
            log.info("game version saved, platform={}, clientVersion={}, resourceVersion={}, reviewClientVersion={}",
                    version.getPlatform(), version.getClientVersion(), version.getResourceVersion(), version.getReviewClientVersion());
            reply(session, Message.valueSuccess(""), attachment);
        } catch (IllegalArgumentException exception) {
            reply(session, Message.valueError(exception.getMessage()), attachment);
        } catch (RuntimeException exception) {
            log.error("failed to save game version", exception);
            reply(session, Message.valueError("save failed: " + exception.getMessage()), attachment);
        }
    }

    private static GameVersionInfo toInfo(GameVersion gameVersion) {
        GameVersionInfo info = new GameVersionInfo();
        info.setPlatform(gameVersion.getPlatform());
        info.setClientVersion(gameVersion.getClientVersion());
        info.setResourceVersion(gameVersion.getResourceVersion());
        info.setReviewClientVersion(gameVersion.getReviewClientVersion() == null ? "" : gameVersion.getReviewClientVersion());
        return info;
    }

    private static void reply(Session session, Object packet, SignalAttachment attachment) {
        NetContext.getRouter().send(session, packet, attachment);
    }
}
