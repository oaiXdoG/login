package com.oaixdog.loginserver.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.oaixdog.common.redis.RedisService;
import com.oaixdog.loginserver.config.ApplicationProperties;
import com.oaixdog.loginserver.constants.Platform;
import com.oaixdog.loginserver.constants.ServerType;
import com.oaixdog.loginserver.entity.GameServer;
import com.oaixdog.loginserver.entity.GameVersion;
import com.oaixdog.loginserver.entity.LoginUser;
import com.oaixdog.loginserver.exception.BusinessException;
import com.oaixdog.loginserver.mapper.LoginUserMapper;
import com.oaixdog.loginserver.pojo.LoginTicketData;
import com.oaixdog.loginserver.pojo.RoomInfo;
import com.oaixdog.loginserver.pojo.douyin.DouyinLiveRoomInfo;
import com.oaixdog.loginserver.protocol.LoginResponse;
import com.oaixdog.protocol.constants.RedisKey;
import com.zfoo.protocol.util.JsonUtils;
import com.zfoo.protocol.util.StringUtils;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.OffsetDateTime;

@Service
@RequiredArgsConstructor
public class LoginService {

    private static final Logger log = LoggerFactory.getLogger(LoginService.class);

    private final ApplicationProperties properties;

    private final LoginUserMapper loginUserMapper;

    private final DouyinService douyinService;

    private final LoginTicketService loginTicketService;

    private final GameServerService gameServerService;

    private final VersionService versionService;

    private final RedisService redisService;

    public LoginResponse login(int platform, String token, String clientVersion, String resourceVersion, String loginIp) throws Exception {
        String openId = null;
        long roomId = 0;
        String nickname = "";
        String avatarUrl = "";
        switch (platform) {
            case Platform.Douyin:
                DouyinLiveRoomInfo liveRoomInfo = douyinService.getLiveRoomInfo(token);
                openId = liveRoomInfo.anchorOpenId();
                roomId = liveRoomInfo.roomId();
                nickname = liveRoomInfo.nickName() == null ? "" : liveRoomInfo.nickName();
                avatarUrl = liveRoomInfo.avatarUrl() == null ? "" : liveRoomInfo.avatarUrl();
                break;
            case Platform.Local:
                if (StringUtils.isBlank(token)) {
                    throw new BusinessException("local login account is required");
                }
                openId = token;
                nickname = token;
                break;
            default:
                throw new BusinessException("unsupported login platform " + platform);
        }
        LoginUser loginUser = loginUserMapper.selectOne(
                Wrappers.lambdaQuery(LoginUser.class)
                        .eq(LoginUser::getPlatform, platform)
                        .eq(LoginUser::getAnchorOpenId, openId)
        );

        if (loginUser == null) {
            GameServer onlineServer = gameServerService.findServer(platform, ServerType.Online);
            if (onlineServer == null) {
                throw new BusinessException(BusinessException.NO_AVAILABLE_SERVER, "server is busy");
            }
            loginUser = new LoginUser();
            loginUser.setPlatform(platform);
            loginUser.setAnchorOpenId(openId);
            loginUser.setNickname(nickname);
            loginUser.setAvatarUrl(avatarUrl);
            loginUser.setLoginIp(loginIp);
            loginUser.setClientVersion(clientVersion);
            loginUser.setResourceVersion(resourceVersion);
            loginUser.setServerId(onlineServer.getServerId());
            loginUserMapper.insert(loginUser);
        }

        // 本地账号沿用已绑定的 roomId，没有就按账号 id 生成
        if (platform == Platform.Local) {
            roomId = loginUser.getRoomId() == null ? Platform.LocalRoomIdBase + loginUser.getId() : loginUser.getRoomId();
        }

        GameVersion gameVersion = versionService.getGameVersion(platform);
        boolean review = clientVersion.equals(gameVersion.getReviewClientVersion());
        GameServer server;
        if (review) {
            server = gameServerService.findServer(platform, ServerType.Review);
        } else {
            server = gameServerService.getGameServer(loginUser.getServerId());
        }

        if (server == null) {
            log.warn("no game server, platform={}, userServerId={}", platform, loginUser.getServerId());
            throw new BusinessException(BusinessException.NO_AVAILABLE_SERVER, "server is busy");
        }

        switch (platform) {
            case Platform.Douyin:
                douyinService.startLiveDataTasks(String.valueOf(roomId));
                break;
            case Platform.Local:
                break;
        }

        loginUser.setRoomId(roomId);
        loginUser.setNickname(nickname);
        loginUser.setAvatarUrl(avatarUrl);
        loginUser.setLoginIp(loginIp);
        loginUser.setClientVersion(clientVersion);
        loginUser.setResourceVersion(resourceVersion);
        loginUser.setUpdatedAt(OffsetDateTime.now());
        loginUserMapper.updateById(loginUser);

        long expireAt = System.currentTimeMillis() + properties.getTicketExpireSeconds() * 1000L;
        LoginTicketData ticketData = LoginTicketData.valueOf(loginUser.getId(), loginUser.getAnchorOpenId(), String.valueOf(roomId), expireAt);
        String loginTicket = loginTicketService.encrypt(JsonUtils.object2String(ticketData));

        // 记录直播间所在的游戏服和主播，回调服按 roomId 查询
        RoomInfo roomInfo = RoomInfo.valueOf(server.getServerId(), loginUser.getAnchorOpenId());
        redisService.set(RedisKey.ROOM_SERVER_KEY + roomId, JsonUtils.object2String(roomInfo), Duration.ofDays(3));

        log.info("login success, userId={}, platform={}, openId={}, roomId={}, serverId={}, host={}, port={}, clientVersion={}, resourceVersion={}, ip={}",
                loginUser.getId(), platform, openId, roomId, server.getServerId(), server.getHost(), server.getPort(), clientVersion, resourceVersion, loginIp);
        return LoginResponse.valueOf(loginTicket, server.getHost(), server.getPort());
    }
}
