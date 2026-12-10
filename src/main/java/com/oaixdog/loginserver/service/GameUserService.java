package com.oaixdog.loginserver.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.oaixdog.loginserver.entity.LoginUser;
import com.oaixdog.loginserver.mapper.LoginUserMapper;
import com.zfoo.protocol.util.StringUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.Collection;
import java.util.List;

/**
 * Looking up users (from admin), used to fill the gray list.
 */
@Service
@RequiredArgsConstructor
public class GameUserService {

    private static final int LIST_LIMIT = 50;

    private final LoginUserMapper loginUserMapper;

    /**
     * Users whose id equals the keyword, or whose account or nickname contains it. Blank keyword: none.
     */
    public List<LoginUser> listUsers(String keyword) {
        if (StringUtils.isBlank(keyword)) {
            return List.of();
        }
        String text = keyword.trim();
        boolean isId = text.matches("[0-9]{1,18}");
        return loginUserMapper.selectList(Wrappers.<LoginUser>lambdaQuery()
                .like(LoginUser::getAccount, text).or().like(LoginUser::getNickname, text)
                .or(isId, id -> id.eq(LoginUser::getId, isId ? Long.valueOf(text) : 0L))
                .orderByDesc(LoginUser::getUpdatedAt).last("LIMIT " + LIST_LIMIT));
    }

    public List<LoginUser> listUsersById(Collection<Long> ids) {
        return ids.isEmpty() ? List.of() : loginUserMapper.selectList(Wrappers.<LoginUser>lambdaQuery().in(LoginUser::getId, ids));
    }
}
