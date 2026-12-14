package com.oaixdog.loginserver.controller;

import com.oaixdog.loginserver.constants.ServerType;
import com.oaixdog.loginserver.entity.GameServer;
import com.oaixdog.loginserver.exception.BusinessException;
import com.oaixdog.loginserver.service.GamePlatformService;
import com.oaixdog.loginserver.service.GameServerService;
import com.oaixdog.protocol.login.GamePlatformInfo;
import com.oaixdog.protocol.login.GamePlatformList;
import com.oaixdog.protocol.login.GamePlatformListResult;
import com.oaixdog.protocol.login.GameServerAdd;
import com.oaixdog.protocol.login.GameServerInfo;
import com.oaixdog.protocol.login.GameServerList;
import com.oaixdog.protocol.login.GameServerListResult;
import com.oaixdog.protocol.login.GameServerRemove;
import com.oaixdog.protocol.login.GameServerUpdate;
import com.zfoo.net.NetContext;
import com.zfoo.net.anno.PacketReceiver;
import com.zfoo.net.packet.common.Message;
import com.zfoo.net.router.attachment.SignalAttachment;
import com.zfoo.net.session.Session;
import com.zfoo.protocol.util.StringUtils;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

@Component
@RequiredArgsConstructor
public class AdminController {

    private static final Logger log = LoggerFactory.getLogger(AdminController.class);

    private final GameServerService gameServerService;

    private final GamePlatformService gamePlatformService;

    @PacketReceiver
    public void atGameServerList(Session session, GameServerList request, SignalAttachment attachment) {
        List<GameServerInfo> servers = new ArrayList<>();
        for (GameServer gameServer : gameServerService.listGameServers()) {
            GameServerInfo info = new GameServerInfo();
            info.setId(gameServer.getId());
            info.setServerId(gameServer.getServerId());
            info.setServerType(gameServer.getServerType());
            info.setPlatform(gameServer.getPlatform());
            info.setHost(gameServer.getHost());
            info.setPort(gameServer.getPort() == null ? 0 : gameServer.getPort());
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
        NetContext.getRouter().send(session, result, attachment);
        log.info("gameServer list :{}", result);
    }

    @PacketReceiver
    public void atGameServerAdd(Session session, GameServerAdd request, SignalAttachment attachment) {
        try {
            GameServerInfo server = request.getServer();
            // 校验请求参数
            if (server == null) {
                throw new BusinessException("server is required");
            }
            if (server.getServerId() <= 0) {
                throw new BusinessException("serverId must be positive");
            }
            if (server.getServerType() != ServerType.Online && server.getServerType() != ServerType.Review) {
                throw new BusinessException("serverType is invalid");
            }
            if (gamePlatformService.invalidPlatformId(server.getPlatform())) {
                throw new BusinessException("unsupported platform " + server.getPlatform());
            }
            if (StringUtils.isBlank(server.getHost())) {
                throw new BusinessException("host is required");
            }
            if (server.getPort() < 1 || server.getPort() > 65535) {
                throw new BusinessException("port is invalid");
            }
            if (server.getSshPort() < 0 || server.getSshPort() > 65535) {
                throw new BusinessException("ssh port is invalid");
            }

            // 新增游戏服
            GameServer gameServer = new GameServer();
            gameServer.setServerId(server.getServerId());
            gameServer.setServerType(server.getServerType());
            gameServer.setPlatform(server.getPlatform());
            gameServer.setHost(server.getHost());
            gameServer.setPort(server.getPort());
            gameServer.setSshHost(server.getSshHost() == null ? "" : server.getSshHost());
            gameServer.setSshPort(server.getSshPort() == 0 ? 22 : server.getSshPort());
            gameServer.setSshUser(server.getSshUser() == null ? "" : server.getSshUser());
            gameServer.setDeployDir(server.getDeployDir() == null ? "" : server.getDeployDir());
            gameServerService.addGameServer(gameServer);

            log.info("game server added, id={}, serverId={}, serverType={}, platform={}, host={}, port={}",
                    gameServer.getId(), gameServer.getServerId(), gameServer.getServerType(), gameServer.getPlatform(), gameServer.getHost(), gameServer.getPort());
            NetContext.getRouter().send(session, Message.valueSuccess(""), attachment);
        } catch (BusinessException exception) {
            log.warn("game server add rejected: {}", exception.getMessage());
            NetContext.getRouter().send(session, Message.valueError(exception.getMessage()), attachment);
        } catch (Exception exception) {
            log.error("failed to add game server", exception);
            NetContext.getRouter().send(session, Message.valueError("add failed: " + exception.getMessage()), attachment);
        }
    }

    @PacketReceiver
    public void atGameServerUpdate(Session session, GameServerUpdate request, SignalAttachment attachment) {
        try {
            GameServerInfo server = request.getServer();
            // 校验请求参数
            if (server == null) {
                throw new BusinessException("server is required");
            }
            if (server.getId() <= 0) {
                throw new BusinessException("id is required");
            }
            if (server.getServerId() <= 0) {
                throw new BusinessException("serverId must be positive");
            }
            if (server.getServerType() != ServerType.Online && server.getServerType() != ServerType.Review) {
                throw new BusinessException("serverType is invalid");
            }
            if (gamePlatformService.invalidPlatformId(server.getPlatform())) {
                throw new BusinessException("unsupported platform " + server.getPlatform());
            }
            if (StringUtils.isBlank(server.getHost())) {
                throw new BusinessException("host is required");
            }
            if (server.getPort() < 1 || server.getPort() > 65535) {
                throw new BusinessException("port is invalid");
            }
            if (server.getSshPort() < 0 || server.getSshPort() > 65535) {
                throw new BusinessException("ssh port is invalid");
            }

            GameServer gameServer = new GameServer();
            gameServer.setId(server.getId());
            gameServer.setServerId(server.getServerId());
            gameServer.setServerType(server.getServerType());
            gameServer.setPlatform(server.getPlatform());
            gameServer.setHost(server.getHost());
            gameServer.setPort(server.getPort());
            gameServer.setSshHost(server.getSshHost() == null ? "" : server.getSshHost());
            gameServer.setSshPort(server.getSshPort() == 0 ? 22 : server.getSshPort());
            gameServer.setSshUser(server.getSshUser() == null ? "" : server.getSshUser());
            gameServer.setDeployDir(server.getDeployDir() == null ? "" : server.getDeployDir());
            gameServerService.updateGameServer(gameServer);

            log.info("game server updated, id={}, serverId={}, serverType={}, platform={}, host={}, port={}",
                    gameServer.getId(), gameServer.getServerId(), gameServer.getServerType(), gameServer.getPlatform(), gameServer.getHost(), gameServer.getPort());
            NetContext.getRouter().send(session, Message.valueSuccess(""), attachment);
        } catch (BusinessException exception) {
            log.warn("game server update rejected: {}", exception.getMessage());
            NetContext.getRouter().send(session, Message.valueError(exception.getMessage()), attachment);
        } catch (Exception exception) {
            log.error("failed to update game server", exception);
            NetContext.getRouter().send(session, Message.valueError("update failed: " + exception.getMessage()), attachment);
        }
    }

    @PacketReceiver
    public void atGameServerRemove(Session session, GameServerRemove request, SignalAttachment attachment) {
        try {
            long id = request.getId();
            if (id <= 0) {
                throw new BusinessException("id is required");
            }
            gameServerService.removeGameServer(id);
            log.info("game server removed, id={}", id);
            NetContext.getRouter().send(session, Message.valueSuccess(""), attachment);
        } catch (BusinessException exception) {
            log.warn("game server remove rejected: {}", exception.getMessage());
            NetContext.getRouter().send(session, Message.valueError(exception.getMessage()), attachment);
        } catch (Exception exception) {
            log.error("failed to remove game server", exception);
            NetContext.getRouter().send(session, Message.valueError("remove failed: " + exception.getMessage()), attachment);
        }
    }

    @PacketReceiver
    public void atGamePlatformList(Session session, GamePlatformList request, SignalAttachment attachment) {
        List<GamePlatformInfo> platforms = new ArrayList<>();
        for (Map.Entry<Integer, String> entry : gamePlatformService.getPlatformMap().entrySet()) {
            GamePlatformInfo info = new GamePlatformInfo();
            info.setPlatformId(entry.getKey());
            info.setPlatform(entry.getValue());
            platforms.add(info);
        }
        platforms.sort(Comparator.comparingInt(GamePlatformInfo::getPlatformId));
        GamePlatformListResult result = new GamePlatformListResult();
        result.setCode(1);
        result.setMessage("");
        result.setPlatforms(platforms);
        NetContext.getRouter().send(session, result, attachment);
    }

}
