package com.oaixdog.loginserver.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.oaixdog.loginserver.entity.GameServer;
import com.oaixdog.loginserver.exception.BusinessException;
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

    private final Map<Long, GameServer> gameServerIdCache = new ConcurrentHashMap<>();

    @Override
    public void afterPropertiesSet() {
        try {
            for (GameServer gameServer : gameServerMapper.selectList(null)) {
                gameServerCache.put(gameServer.getServerId(), gameServer);
                gameServerIdCache.put(gameServer.getId(), gameServer);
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
            gameServerIdCache.putIfAbsent(found.getId(), found);
        }
        return found;
    }

    // 按条件筛选游戏服并按 id 升序排列（-1 表示不筛选）
    public List<GameServer> listGameServers(int platform, int serverType, int serverId) {
        List<GameServer> servers = new ArrayList<>();
        for (GameServer server : gameServerCache.values()) {
            if (platform != -1 && server.getPlatform() != platform) {
                continue;
            }
            if (serverType != -1 && server.getServerType() != serverType) {
                continue;
            }
            if (serverId != -1 && server.getServerId() != serverId) {
                continue;
            }
            servers.add(server);
        }
        servers.sort(Comparator.comparing(GameServer::getId));
        return servers;
    }

    // 新增游戏服，serverId 重复则报错
    public synchronized void addGameServer(GameServer gameServer) {
        if (getGameServer(gameServer.getServerId()) != null) {
            throw new BusinessException("serverId already exists: " + gameServer.getServerId());
        }
        OffsetDateTime now = OffsetDateTime.now();
        gameServer.setId(null);
        gameServer.setCreatedAt(now);
        gameServer.setUpdatedAt(now);
        gameServerMapper.insert(gameServer);
        gameServerCache.put(gameServer.getServerId(), gameServer);
        gameServerIdCache.put(gameServer.getId(), gameServer);
    }

    // 按主键 id 修改游戏服并同步缓存
    public synchronized void updateGameServer(GameServer gameServer) {
        GameServer exist = gameServerIdCache.get(gameServer.getId());
        if (exist == null) {
            throw new BusinessException("game server not found, id=" + gameServer.getId());
        }
        gameServer.setCreatedAt(exist.getCreatedAt());
        gameServer.setUpdatedAt(OffsetDateTime.now());
        gameServerMapper.updateById(gameServer);
        gameServerCache.remove(exist.getServerId());
        gameServerCache.put(gameServer.getServerId(), gameServer);
        gameServerIdCache.put(gameServer.getId(), gameServer);
    }

    // 按主键 id 删除游戏服并同步缓存
    public synchronized void removeGameServer(long id) {
        GameServer exist = gameServerIdCache.get(id);
        if (exist == null) {
            throw new BusinessException("game server not found, id=" + id);
        }
        gameServerMapper.deleteById(id);
        gameServerCache.remove(exist.getServerId());
        gameServerIdCache.remove(id);
    }

}
