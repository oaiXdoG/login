package com.oaixdog.loginserver.service;

import com.oaixdog.loginserver.entity.GamePlatform;
import com.oaixdog.loginserver.mapper.GamePlatformMapper;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Service
@RequiredArgsConstructor
public class GamePlatformService implements InitializingBean {

    private static final Logger log = LoggerFactory.getLogger(GamePlatformService.class);

    private final GamePlatformMapper gamePlatformMapper;

    private final ConcurrentHashMap<Integer, String> platformMap = new ConcurrentHashMap<>();

    @Override
    public void afterPropertiesSet() {
        try {
            List<GamePlatform> gamePlatforms = gamePlatformMapper.selectList(null);
            for (GamePlatform gamePlatform : gamePlatforms) {
                platformMap.put(gamePlatform.getPlatformId(), gamePlatform.getPlatform());
            }
            log.info("preloaded game_platform, count={}", platformMap.size());
        } catch (RuntimeException exception) {
            log.warn("failed to preloaded game_platform, will load on demand", exception);
        }
    }

    public boolean invalidPlatformId(int id) {
        return !platformMap.containsKey(id);
    }

    public Map<Integer, String> getPlatformMap() {
        return platformMap;
    }

}
