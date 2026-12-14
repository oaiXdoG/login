package com.oaixdog.loginserver.service;

import com.oaixdog.loginserver.entity.GamePlatform;
import com.oaixdog.loginserver.exception.BusinessException;
import com.oaixdog.loginserver.mapper.GamePlatformMapper;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;

@Service
@RequiredArgsConstructor
public class GamePlatformService implements InitializingBean {

    private static final Logger log = LoggerFactory.getLogger(GamePlatformService.class);

    private final GamePlatformMapper gamePlatformMapper;

    private final ConcurrentHashMap<Integer, GamePlatform> platformMap = new ConcurrentHashMap<>();

    private final ConcurrentHashMap<Integer, GamePlatform> platformIdMap = new ConcurrentHashMap<>();

    @Override
    public void afterPropertiesSet() {
        try {
            List<GamePlatform> gamePlatforms = gamePlatformMapper.selectList(null);
            for (GamePlatform gamePlatform : gamePlatforms) {
                platformMap.put(gamePlatform.getPlatformId(), gamePlatform);
                platformIdMap.put(gamePlatform.getId(), gamePlatform);
            }
            log.info("preloaded game_platform, count={}", platformMap.size());
        } catch (RuntimeException exception) {
            log.warn("failed to preloaded game_platform, will load on demand", exception);
        }
    }

    public boolean invalidPlatformId(int id) {
        return !platformMap.containsKey(id);
    }

    public List<GamePlatform> listGamePlatforms() {
        List<GamePlatform> list = new ArrayList<>(platformMap.values());
        list.sort(Comparator.comparing(GamePlatform::getId));
        return list;
    }

    // 新增平台，platformId 重复则报错
    public synchronized void addGamePlatform(GamePlatform gamePlatform) {
        if (platformMap.containsKey(gamePlatform.getPlatformId())) {
            throw new BusinessException("platformId already exists: " + gamePlatform.getPlatformId());
        }
        gamePlatform.setId(null);
        gamePlatformMapper.insert(gamePlatform);
        platformMap.put(gamePlatform.getPlatformId(), gamePlatform);
        platformIdMap.put(gamePlatform.getId(), gamePlatform);
    }

    // 按主键 id 修改平台并同步缓存
    public synchronized void updateGamePlatform(GamePlatform gamePlatform) {
        GamePlatform exist = platformIdMap.get(gamePlatform.getId());
        if (exist == null) {
            throw new BusinessException("game platform not found, id=" + gamePlatform.getId());
        }
        gamePlatformMapper.updateById(gamePlatform);
        platformMap.remove(exist.getPlatformId());
        platformMap.put(gamePlatform.getPlatformId(), gamePlatform);
        platformIdMap.put(gamePlatform.getId(), gamePlatform);
    }

    // 按主键 id 删除平台并同步缓存
    public synchronized void removeGamePlatform(int id) {
        GamePlatform exist = platformIdMap.get(id);
        if (exist == null) {
            throw new BusinessException("game platform not found, id=" + id);
        }
        gamePlatformMapper.deleteById(id);
        platformMap.remove(exist.getPlatformId());
        platformIdMap.remove(id);
    }

}
