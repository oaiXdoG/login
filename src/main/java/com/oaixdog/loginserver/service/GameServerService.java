package com.oaixdog.loginserver.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.oaixdog.loginserver.entity.GameServer;
import com.oaixdog.loginserver.mapper.GameServerMapper;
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

    private final Map<Integer, GameServer> gameServerCache = new ConcurrentHashMap<>();

    @Override
    public void afterPropertiesSet() {
        try {
            for (GameServer gameServer : gameServerMapper.selectList(null)) {
                gameServerCache.put(gameServer.getServerId(), gameServer);
            }
            log.info("preloaded game_server, count={}", gameServerCache.size());
        } catch (RuntimeException exception) {
            log.warn("failed to preload game_server, will load on demand", exception);
        }
    }

    public GameServer findServer(int platform, int serverType) {
        GameServer gameServer = null;
        for (GameServer server : gameServerCache.values()) {
            if (server.getPlatform() != platform) {
                continue;
            }

            if (server.getServerType() != serverType) {
                continue;
            }

            gameServer = server;
            break;
        }
        return gameServer;
    }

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

    public List<GameServer> listGameServers() {
        List<GameServer> servers = new ArrayList<>(gameServerCache.values());
        servers.sort(Comparator.comparing(GameServer::getServerId));
        return servers;
    }

}
