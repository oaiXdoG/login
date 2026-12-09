package com.oaixdog.loginserver.service;

import com.oaixdog.loginserver.config.ApplicationProperties;
import com.oaixdog.loginserver.entity.GameServer;
import com.oaixdog.loginserver.mapper.GameServerMapper;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

/**
 * game_server rows plus each server's physical state.
 * Rows: loaded into memory at startup; reads hit memory first, then the DB on a miss (and fill memory).
 * Physical state lives only in memory: running when a heartbeat arrived within the timeout, stopped otherwise,
 * maintenance when the admin set it (heartbeats are still accepted, but the server is not selected). After a login restart every server is stopped and not in maintenance.
 */
@Service
@RequiredArgsConstructor
public class GameServerService implements InitializingBean {

    private static final Logger log = LoggerFactory.getLogger(GameServerService.class);

    private final ApplicationProperties properties;
    private final GameServerMapper gameServerMapper;

    private final Map<Integer, GameServer> gameServerCache = new ConcurrentHashMap<>();
    // serverId -> last heartbeat time, epoch millis
    private final Map<Integer, Long> lastHeartbeats = new ConcurrentHashMap<>();
    private final Set<Integer> maintenanceServers = ConcurrentHashMap.newKeySet();

    public enum ServerStatus {
        RUNNING("running"),
        STOPPED("stopped"),
        MAINTENANCE("maintenance");

        private final String value;

        ServerStatus(String value) {
            this.value = value;
        }

        public String value() {
            return value;
        }
    }

    @Override
    public void afterPropertiesSet() {
        try {
            for (GameServer gameServer : gameServerMapper.selectList(null)) {
                gameServerCache.put(gameServer.getServerId(), gameServer);
            }
            log.info("preloaded game_server, count={}", gameServerCache.size());
        } catch (RuntimeException exception) {
            // Do not block startup; a server is loaded on demand when its first heartbeat arrives.
            log.warn("failed to preload game_server, will load on demand", exception);
        }
    }

    public GameServer getGameServer(int serverId) {
        GameServer gameServer = gameServerCache.get(serverId);
        if (gameServer != null) {
            return gameServer;
        }
        gameServer = gameServerMapper.selectById(serverId);
        if (gameServer == null) {
            return null;
        }
        GameServer existing = gameServerCache.putIfAbsent(serverId, gameServer);
        return existing != null ? existing : gameServer;
    }

    public List<GameServer> listGameServers() {
        List<GameServer> servers = new ArrayList<>(gameServerCache.values());
        servers.sort(Comparator.comparing(GameServer::getServerId));
        return servers;
    }

    /**
     * @return false when serverId is not in game_server
     */
    public boolean heartbeat(int serverId) {
        if (getGameServer(serverId) == null) {
            return false;
        }
        lastHeartbeats.put(serverId, System.currentTimeMillis());
        return true;
    }

    /**
     * @return false when serverId is not in game_server
     */
    public boolean setMaintenance(int serverId, boolean maintenance) {
        if (getGameServer(serverId) == null) {
            return false;
        }
        if (maintenance) {
            maintenanceServers.add(serverId);
        } else {
            maintenanceServers.remove(serverId);
        }
        return true;
    }

    public ServerStatus status(int serverId) {
        if (maintenanceServers.contains(serverId)) {
            return ServerStatus.MAINTENANCE;
        }
        Long lastHeartbeat = lastHeartbeats.get(serverId);
        long timeoutMillis = properties.getGameServerHeartbeatTimeoutSeconds() * 1000L;
        if (lastHeartbeat != null && System.currentTimeMillis() - lastHeartbeat <= timeoutMillis) {
            return ServerStatus.RUNNING;
        }
        return ServerStatus.STOPPED;
    }

    /**
     * A random running server of the platform and group, or null when there is none.
     */
    public GameServer selectServer(String platform, String serverGroup) {
        List<GameServer> candidates = new ArrayList<>();
        for (GameServer gameServer : gameServerCache.values()) {
            if (platform.equals(VersionService.normalizePlatform(gameServer.getPlatform()))
                    && serverGroup.equals(gameServer.getServerGroup())
                    && status(gameServer.getServerId()) == ServerStatus.RUNNING) {
                candidates.add(gameServer);
            }
        }
        if (candidates.isEmpty()) {
            return null;
        }
        return candidates.get(ThreadLocalRandom.current().nextInt(candidates.size()));
    }
}
