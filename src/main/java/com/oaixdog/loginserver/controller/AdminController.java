package com.oaixdog.loginserver.controller;

import com.oaixdog.loginserver.entity.GameServer;
import com.oaixdog.loginserver.protocol.ApiResponse;
import com.oaixdog.loginserver.service.GameServerService;
import com.oaixdog.protocol.login.GameServerInfo;
import com.oaixdog.protocol.login.GameServerList;
import com.oaixdog.protocol.login.GameServerListResult;
import com.zfoo.net.NetContext;
import com.zfoo.net.anno.PacketReceiver;
import com.zfoo.net.router.attachment.SignalAttachment;
import com.zfoo.net.session.Session;
import io.netty.handler.codec.http.HttpResponseStatus;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

@Component
@RequiredArgsConstructor
public class AdminController {

    private static final Logger log = LoggerFactory.getLogger(AdminController.class);

    private final GameServerService gameServerService;

    @PacketReceiver
    public void atGameServerList(Session session, GameServerList request, SignalAttachment attachment) {
        List<GameServerInfo> servers = new ArrayList<>();
        for (GameServer gameServer : gameServerService.listGameServers()) {
            GameServerInfo info = new GameServerInfo();
            info.setServerId(gameServer.getServerId());
            info.setServerType(gameServer.getServerType());
            info.setPlatform(gameServer.getPlatform());
            info.setHost(gameServer.getHost());
            info.setPort(gameServer.getPort() == null ? 0 : gameServer.getPort());
            info.setSshHost(gameServer.getSshHost() == null ? "" : gameServer.getSshHost());
            info.setSshPort(gameServer.getSshPort() == null ? 0 : gameServer.getSshPort());
            info.setSshUser(gameServer.getSshUser() == null ? "" : gameServer.getSshUser());
            info.setDeployDir(gameServer.getDeployDir() == null ? "" : gameServer.getDeployDir());
            servers.add(info);
        }
        GameServerListResult result = new GameServerListResult();
        result.setCode(1);
        result.setMessage("");
        result.setServers(servers);
        NetContext.getRouter().send(session, result, attachment);
        log.info("gameServer list :{}", result);
    }


}
