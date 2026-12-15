package com.oaixdog.loginserver.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.oaixdog.loginserver.entity.GameServer;
import com.oaixdog.loginserver.exception.BusinessException;
import com.oaixdog.loginserver.mapper.GameServerMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;
import java.util.List;

@Service
@RequiredArgsConstructor
public class GameServerService {

    private final GameServerMapper gameServerMapper;

    public GameServer findServer(int platform, int serverType) {
        return gameServerMapper.selectOne(Wrappers.lambdaQuery(GameServer.class)
                .eq(GameServer::getPlatform, platform)
                .eq(GameServer::getServerType, serverType)
                .orderByAsc(GameServer::getServerId)
                .last("LIMIT 1"));
    }

    public GameServer getGameServer(int serverId) {
        return gameServerMapper.selectOne(Wrappers.lambdaQuery(GameServer.class)
                .eq(GameServer::getServerId, serverId));
    }

    // 按条件筛选游戏服并按 id 升序排列（-1 表示不筛选）
    public List<GameServer> listGameServers(int platform, int serverType, int serverId) {
        LambdaQueryWrapper<GameServer> query = Wrappers.lambdaQuery(GameServer.class);
        if (platform != -1) {
            query.eq(GameServer::getPlatform, platform);
        }
        if (serverType != -1) {
            query.eq(GameServer::getServerType, serverType);
        }
        if (serverId != -1) {
            query.eq(GameServer::getServerId, serverId);
        }
        query.orderByAsc(GameServer::getId);
        return gameServerMapper.selectList(query);
    }

    // 新增游戏服，serverId 重复则报错
    public void addGameServer(GameServer gameServer) {
        if (getGameServer(gameServer.getServerId()) != null) {
            throw new BusinessException("serverId already exists: " + gameServer.getServerId());
        }
        OffsetDateTime now = OffsetDateTime.now();
        gameServer.setId(null);
        gameServer.setCreatedAt(now);
        gameServer.setUpdatedAt(now);
        gameServerMapper.insert(gameServer);
    }

    // 按主键 id 修改游戏服
    public void updateGameServer(GameServer gameServer) {
        gameServer.setUpdatedAt(OffsetDateTime.now());
        if (gameServerMapper.updateById(gameServer) == 0) {
            throw new BusinessException("game server not found, id=" + gameServer.getId());
        }
    }

    // 按主键 id 删除游戏服
    public void removeGameServer(long id) {
        if (gameServerMapper.deleteById(id) == 0) {
            throw new BusinessException("game server not found, id=" + id);
        }
    }

}
