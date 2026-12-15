package com.oaixdog.loginserver.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.oaixdog.loginserver.entity.GamePlatform;
import com.oaixdog.loginserver.exception.BusinessException;
import com.oaixdog.loginserver.mapper.GamePlatformMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
@RequiredArgsConstructor
public class GamePlatformService {

    private final GamePlatformMapper gamePlatformMapper;

    public boolean invalidPlatformId(int id) {
        return !gamePlatformMapper.exists(Wrappers.lambdaQuery(GamePlatform.class)
                .eq(GamePlatform::getPlatformId, id));
    }

    public List<GamePlatform> listGamePlatforms() {
        return gamePlatformMapper.selectList(Wrappers.lambdaQuery(GamePlatform.class)
                .orderByAsc(GamePlatform::getId));
    }

    // 新增平台，platformId 重复则报错
    public void addGamePlatform(GamePlatform gamePlatform) {
        if (!invalidPlatformId(gamePlatform.getPlatformId())) {
            throw new BusinessException("platformId already exists: " + gamePlatform.getPlatformId());
        }
        gamePlatform.setId(null);
        gamePlatformMapper.insert(gamePlatform);
    }

    // 按主键 id 修改平台（不允许修改 platformId）
    public void updateGamePlatform(GamePlatform gamePlatform) {
        GamePlatform exist = gamePlatformMapper.selectById(gamePlatform.getId());
        if (exist == null) {
            throw new BusinessException("game platform not found, id=" + gamePlatform.getId());
        }
        gamePlatform.setPlatformId(exist.getPlatformId());
        gamePlatformMapper.updateById(gamePlatform);
    }

    // 按主键 id 删除平台
    public void removeGamePlatform(int id) {
        if (gamePlatformMapper.deleteById(id) == 0) {
            throw new BusinessException("game platform not found, id=" + id);
        }
    }

}
