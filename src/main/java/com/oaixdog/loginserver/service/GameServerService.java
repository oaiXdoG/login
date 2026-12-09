package com.oaixdog.loginserver.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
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
