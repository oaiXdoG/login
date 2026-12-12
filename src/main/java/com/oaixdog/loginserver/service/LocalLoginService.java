package com.oaixdog.loginserver.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.oaixdog.loginserver.config.ApplicationProperties;
import com.oaixdog.loginserver.entity.LoginUser;
import com.oaixdog.loginserver.mapper.LoginUserMapper;
import com.oaixdog.loginserver.pojo.GamePlatform;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * What is local test login's own: the user of an account. LoginService.login drives the login.
 */
@Service
@RequiredArgsConstructor
public class LocalLoginService {

    private final ApplicationProperties properties;
    private final LoginUserMapper loginUserMapper;

    public LoginUser findUser(String account) {
        return loginUserMapper.selectOne(Wrappers.<LoginUser>lambdaQuery().eq(LoginUser::getAccount, account.trim()));
    }

    public LoginUser saveUser(String account, String loginIp) {
        return loginUserMapper.upsertLocal(GamePlatform.LOCAL.getCode(), properties.getDouyinAppId(), account.trim(), loginIp);
    }
}
