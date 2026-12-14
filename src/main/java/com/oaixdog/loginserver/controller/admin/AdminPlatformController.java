package com.oaixdog.loginserver.controller.admin;

import com.oaixdog.loginserver.service.GamePlatformService;
import com.oaixdog.protocol.login.GamePlatformInfo;
import com.oaixdog.protocol.login.GamePlatformList;
import com.oaixdog.protocol.login.GamePlatformListResult;
import com.zfoo.net.NetContext;
import com.zfoo.net.anno.PacketReceiver;
import com.zfoo.net.router.attachment.SignalAttachment;
import com.zfoo.net.session.Session;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

@Component
@RequiredArgsConstructor
public class AdminPlatformController {

    private final GamePlatformService gamePlatformService;

    @PacketReceiver
    public void atGamePlatformList(Session session, GamePlatformList request, SignalAttachment attachment) {
        List<GamePlatformInfo> platforms = new ArrayList<>();
        for (Map.Entry<Integer, String> entry : gamePlatformService.getPlatformMap().entrySet()) {
            GamePlatformInfo info = new GamePlatformInfo();
            info.setPlatformId(entry.getKey());
            info.setPlatform(entry.getValue());
            platforms.add(info);
        }
        platforms.sort(Comparator.comparingInt(GamePlatformInfo::getPlatformId));
        GamePlatformListResult result = new GamePlatformListResult();
        result.setCode(1);
        result.setPlatforms(platforms);
        NetContext.getRouter().send(session, result, attachment);
    }

}
