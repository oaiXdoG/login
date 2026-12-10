package com.oaixdog.loginserver.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.oaixdog.loginserver.entity.LoginUser;
import com.oaixdog.loginserver.mapper.LoginUserMapper;
import com.zfoo.protocol.util.StringUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * Binding users to a game server (from admin), used for test accounts.
 */
@Service
@RequiredArgsConstructor
public class GameUserService {

    private static final int LIST_LIMIT = 50;

    private final LoginUserMapper loginUserMapper;
    private final GameServerService gameServerService;

    public boolean hasBoundUser() {
        return loginUserMapper.exists(Wrappers.<LoginUser>lambdaQuery().isNotNull(LoginUser::getServerId));
    }

    /**
     * Users whose id equals the keyword, or whose account or nickname contains it. Blank keyword: bound users.
     */
    public List<LoginUser> listUsers(String keyword) {
        var query = Wrappers.<LoginUser>lambdaQuery();
        if (StringUtils.isBlank(keyword)) {
            query.isNotNull(LoginUser::getServerId);
        } else {
            String text = keyword.trim();
            boolean isId = text.matches("[0-9]{1,18}");
            query.and(or -> or.like(LoginUser::getAccount, text).or().like(LoginUser::getNickname, text)
                    .or(isId, id -> id.eq(LoginUser::getId, isId ? Long.valueOf(text) : 0L)));
        }
        return loginUserMapper.selectList(query.orderByDesc(LoginUser::getUpdatedAt).last("LIMIT " + LIST_LIMIT));
    }

    /**
     * @param serverId 0 clears the binding
     */
    public void saveUserServer(long userId, int serverId) {
        if (serverId != 0 && gameServerService.getGameServer(serverId) == null) {
            throw new IllegalArgumentException("game server not found");
        }
        int updated = loginUserMapper.update(null, Wrappers.<LoginUser>lambdaUpdate()
                .set(LoginUser::getServerId, serverId == 0 ? null : serverId).eq(LoginUser::getId, userId));
        if (updated == 0) {
            throw new IllegalArgumentException("user not found");
        }
    }
}
