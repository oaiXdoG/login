package com.oaixdog.loginserver.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.oaixdog.loginserver.config.ApplicationProperties;
import com.oaixdog.loginserver.entity.GameServer;
import com.oaixdog.loginserver.entity.LoginUser;
import com.oaixdog.loginserver.exception.BusinessException;
import com.oaixdog.loginserver.mapper.GameServerMapper;
import com.oaixdog.loginserver.mapper.LoginUserMapper;
import com.oaixdog.loginserver.pojo.GamePlatform;
import com.oaixdog.loginserver.pojo.LoginTicketData;
import com.oaixdog.loginserver.pojo.douyin.DouyinLiveRoomInfo;
import com.oaixdog.loginserver.protocol.LoginResponse;
import com.zfoo.protocol.util.JsonUtils;
import com.zfoo.protocol.util.StringUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.OffsetDateTime;

@Slf4j
@Service
@RequiredArgsConstructor
public class LoginService {

    // 直播间 id -> 游戏服 server_id，回调服按这个 key 把抖音回调转给对应的游戏服
    private static final String ROOM_SERVER_KEY = "room:server:";

    private final ApplicationProperties properties;

    private final GameServerMapper gameServerMapper;

    private final LoginUserMapper loginUserMapper;

    private final DouyinService douyinService;

    private final LoginTicketService loginTicketService;

    private final GameServerService gameServerService;

    private final RedisService redisService;

    public LoginResponse login(GamePlatform gamePlatform, String account, String token, String clientVersion, String resourceVersion, String loginIp, boolean review) {
        String openId = null;
        String roomId = "";
        String nickname = "";
        String avatarUrl = "";
        switch (gamePlatform) {
            case DOUYIN:
                DouyinLiveRoomInfo liveRoomInfo = douyinService.getLiveRoomInfo(token);
                openId = liveRoomInfo.anchorOpenId();
                roomId = String.valueOf(liveRoomInfo.roomId());
                nickname = liveRoomInfo.nickName() == null ? "" : liveRoomInfo.nickName();
                avatarUrl = liveRoomInfo.avatarUrl() == null ? "" : liveRoomInfo.avatarUrl();
                account = null;
                break;
            case LOCAL:
                if (StringUtils.isBlank(account)) {
                    throw new BusinessException("local login account is required");
                }
                account = account.trim();
                openId = account;
                nickname = account;
                break;
        }
        LoginUser loginUser = loginUserMapper.selectOne(
                new QueryWrapper<LoginUser>()
                        .eq("platform", gamePlatform.getCode())
                        .eq("anchor_open_id", openId)
        );

        if (loginUser == null) {
            loginUser = new LoginUser();
            loginUser.setPlatform(gamePlatform.getCode());
            loginUser.setAccount(account);
            loginUser.setAnchorOpenId(openId);
            loginUser.setNickname(nickname);
            loginUser.setAvatarUrl(avatarUrl);
            loginUser.setLoginIp(loginIp);
            loginUser.setClientVersion(clientVersion);
            loginUser.setResourceVersion(resourceVersion);
            loginUserMapper.insert(loginUser);
        }

        GameServer server = loginUser.getServerId() == null ? null : gameServerService.getGameServer(loginUser.getServerId());
        if (server == null) {
            server = gameServerService.findServer(gamePlatform.getCode(), GameServer.GROUP_ONLINE);
        }

        if (review) {
            server = gameServerService.findServer(gamePlatform.getCode(), GameServer.GROUP_REVIEW);
        }

        if (server == null) {
            log.warn("no game server, platform={}, review={}, userServerId={}", gamePlatform.getCode(), review, loginUser.getServerId());
            throw new BusinessException(BusinessException.NO_AVAILABLE_SERVER, "server is under maintenance");
        }

        switch (gamePlatform) {
            case DOUYIN:
                douyinService.startLiveDataTasks(roomId);
                break;
            case LOCAL:
                break;
        }

        loginUser.setNickname(nickname);
        loginUser.setAvatarUrl(avatarUrl);
        loginUser.setLoginIp(loginIp);
        loginUser.setClientVersion(clientVersion);
        loginUser.setResourceVersion(resourceVersion);
        loginUser.setServerId(server.getServerId());
        loginUser.setUpdatedAt(OffsetDateTime.now());
        loginUserMapper.updateById(loginUser);

        long expireAt = System.currentTimeMillis() + properties.getTicketExpireSeconds() * 1000L;
        LoginTicketData ticketData = LoginTicketData.valueOf(loginUser.getId(), loginUser.getAnchorOpenId(), roomId, expireAt);
        String loginTicket = loginTicketService.encrypt(JsonUtils.object2String(ticketData));

        if (StringUtils.isNotBlank(roomId)) {
            redisService.set(ROOM_SERVER_KEY + roomId, String.valueOf(server.getServerId()), Duration.ofSeconds(properties.getTicketExpireSeconds()));
        }

        log.info("login success, userId={}, platform={}, openId={}, roomId={}, serverId={}, host={}, port={}, review={}, clientVersion={}, resourceVersion={}, ip={}",
                loginUser.getId(), gamePlatform.getCode(), openId, roomId, server.getServerId(), server.getHost(), server.getPort(), review, clientVersion, resourceVersion, loginIp);
        return LoginResponse.valueOf(loginTicket, server.getHost(), server.getPort());
    }
}
