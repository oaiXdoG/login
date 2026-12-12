package com.oaixdog.loginserver.service;

import com.oaixdog.loginserver.config.ApplicationProperties;
import com.oaixdog.loginserver.entity.GameServer;
import com.oaixdog.loginserver.entity.LoginUser;
import com.oaixdog.loginserver.exception.BusinessException;
import com.oaixdog.loginserver.mapper.LoginUserMapper;
import com.oaixdog.loginserver.pojo.GamePlatform;
import com.oaixdog.loginserver.protocol.LoginResponse;
import com.zfoo.protocol.util.StringUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * Local test login with an account. Version check, server choice, ticket and login event are shared and live in LoginService.
 */
@Service
@RequiredArgsConstructor
public class LocalLoginService {

    private final ApplicationProperties properties;
    private final LoginUserMapper loginUserMapper;
    private final LoginService loginService;

    /**
     * A local test build is the default platform's build: its version and its servers.
     */
    public LoginResponse login(String account, String clientVersion, String resourceVersion, String loginIp) {
        if (StringUtils.isBlank(account)) {
            throw new BusinessException("local login account is required");
        }
        String trimmedAccount = account.trim();
        LoginUser existing = loginService.findLocalUser(trimmedAccount);
        GameServer gameServer = loginService.chooseServer(VersionService.DEFAULT_PLATFORM, clientVersion, resourceVersion, loginIp, existing);
        String loginPlatform = GamePlatform.LOCAL.getCode();
        LoginUser user = loginUserMapper.upsertLocal(loginPlatform, properties.getDouyinAppId(), trimmedAccount, loginIp);
        // Empty room id: a local login has no room and writes no room route.
        return loginService.finishLogin(user, loginPlatform, "", gameServer, clientVersion, resourceVersion, loginIp);
    }
}
