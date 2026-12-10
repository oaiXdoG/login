package com.oaixdog.loginserver.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.oaixdog.loginserver.entity.GameServer;
import com.oaixdog.loginserver.mapper.GameServerMapper;
import com.oaixdog.loginserver.pojo.GamePlatform;
import com.zfoo.protocol.util.StringUtils;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * game_server rows, loaded into memory at startup. Reads hit memory first, then the DB on a miss (and fill memory).
 */
@Service
@RequiredArgsConstructor
public class GameServerService implements InitializingBean {

    private static final Logger log = LoggerFactory.getLogger(GameServerService.class);

    private final GameServerMapper gameServerMapper;

    // Keyed by server_id (the business number), not by the row id.
    private final Map<Integer, GameServer> gameServerCache = new ConcurrentHashMap<>();

    @Override
    public void afterPropertiesSet() {
        try {
            for (GameServer gameServer : gameServerMapper.selectList(null)) {
                gameServerCache.put(gameServer.getServerId(), gameServer);
            }
            log.info("preloaded game_server, count={}", gameServerCache.size());
        } catch (RuntimeException exception) {
            // Do not block startup; servers are loaded on demand.
            log.warn("failed to preload game_server, will load on demand", exception);
        }
    }

    public List<GameServer> listGameServers() {
        List<GameServer> servers = new ArrayList<>(gameServerCache.values());
        servers.sort(Comparator.comparing(GameServer::getServerId));
        return servers;
    }

    /**
     * Insert or replace the server with this serverId (from admin). DB first, then memory.
     * sshHost, sshPort, sshUser, deployDir are only for admin operations and may be blank (not configured yet).
     */
    public synchronized void saveGameServer(int serverId, String serverGroup, String host, int port, String platform,
                                            String sshHost, int sshPort, String sshUser, String deployDir) {
        if (serverId <= 0) {
            throw new IllegalArgumentException("serverId must be positive");
        }
        if (!GameServer.GROUP_ONLINE.equals(serverGroup) && !GameServer.GROUP_REVIEW.equals(serverGroup)) {
            throw new IllegalArgumentException("serverGroup must be online or review");
        }
        if (StringUtils.isBlank(host)) {
            throw new IllegalArgumentException("host is required");
        }
        if (port < 1 || port > 65535) {
            throw new IllegalArgumentException("port is invalid");
        }
        if (StringUtils.isBlank(platform)) {
            throw new IllegalArgumentException("platform is required");
        }
        if (GamePlatform.of(platform) == null) {
            throw new IllegalArgumentException("unsupported platform " + platform.trim());
        }
        if (sshPort < 0 || sshPort > 65535) {
            throw new IllegalArgumentException("ssh port is invalid");
        }
        OffsetDateTime now = OffsetDateTime.now();
        GameServer gameServer = new GameServer();
        gameServer.setServerId(serverId);
        gameServer.setServerGroup(serverGroup);
        gameServer.setHost(host.trim());
        gameServer.setPort(port);
        gameServer.setPlatform(VersionService.normalizePlatform(platform));
        gameServer.setSshHost(trimToEmpty(sshHost));
        gameServer.setSshPort(sshPort == 0 ? 22 : sshPort);
        gameServer.setSshUser(trimToEmpty(sshUser));
        gameServer.setDeployDir(trimToEmpty(deployDir));
        gameServer.setUpdatedAt(now);
        int updated = gameServerMapper.update(gameServer, Wrappers.<GameServer>lambdaUpdate().eq(GameServer::getServerId, serverId));
        if (updated == 0) {
            gameServer.setCreatedAt(now);
            gameServerMapper.insert(gameServer);
        }
        GameServer saved = gameServerMapper.selectOne(Wrappers.<GameServer>lambdaQuery().eq(GameServer::getServerId, serverId));
        gameServerCache.put(serverId, saved == null ? gameServer : saved);
    }

    /**
     * Delete the server with this serverId (from admin). Fails when it does not exist.
     */
    public synchronized void removeGameServer(int serverId) {
        int deleted = gameServerMapper.delete(Wrappers.<GameServer>lambdaQuery().eq(GameServer::getServerId, serverId));
        gameServerCache.remove(serverId);
        if (deleted == 0) {
            throw new IllegalArgumentException("game server not found");
        }
    }

    /**
     * The server of the platform and group (online / review), or null when there is none. With several rows the smallest server_id wins.
     */
    public GameServer findServer(String platform, String serverGroup) {
        GameServer found = findInCache(platform, serverGroup);
        if (found != null) {
            return found;
        }
        List<GameServer> rows = gameServerMapper.selectList(Wrappers.<GameServer>lambdaQuery()
                .eq(GameServer::getPlatform, platform)
                .eq(GameServer::getServerGroup, serverGroup));
        for (GameServer row : rows) {
            gameServerCache.putIfAbsent(row.getServerId(), row);
        }
        return findInCache(platform, serverGroup);
    }

    /**
     * The server with this serverId, or null.
     */
    public GameServer getGameServer(int serverId) {
        GameServer found = gameServerCache.get(serverId);
        if (found != null) {
            return found;
        }
        found = gameServerMapper.selectOne(Wrappers.<GameServer>lambdaQuery().eq(GameServer::getServerId, serverId));
        if (found != null) {
            gameServerCache.putIfAbsent(serverId, found);
        }
        return found;
    }

    private static String trimToEmpty(String value) {
        return value == null ? "" : value.trim();
    }

    private GameServer findInCache(String platform, String serverGroup) {
        GameServer found = null;
        for (GameServer gameServer : gameServerCache.values()) {
            if (platform.equals(VersionService.normalizePlatform(gameServer.getPlatform()))
                    && serverGroup.equals(gameServer.getServerGroup())
                    && (found == null || gameServer.getServerId() < found.getServerId())) {
                found = gameServer;
            }
        }
        return found;
    }
}
