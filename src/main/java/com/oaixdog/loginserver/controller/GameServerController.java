package com.oaixdog.loginserver.controller;

import com.oaixdog.loginserver.entity.GamePatch;
import com.oaixdog.loginserver.entity.GamePatchGray;
import com.oaixdog.loginserver.entity.GameServer;
import com.oaixdog.loginserver.entity.GameVersion;
import com.oaixdog.loginserver.entity.LoginUser;
import com.oaixdog.loginserver.service.GameServerService;
import com.oaixdog.loginserver.service.GameUserService;
import com.oaixdog.loginserver.service.PatchGrayService;
import com.oaixdog.loginserver.service.VersionService;
import com.oaixdog.loginserver.pojo.GamePlatform;
import com.oaixdog.protocol.login.GamePatchAdd;
import com.oaixdog.protocol.login.GamePatchGrayAdd;
import com.oaixdog.protocol.login.GamePatchGrayInfo;
import com.oaixdog.protocol.login.GamePatchGrayList;
import com.oaixdog.protocol.login.GamePatchGrayListResult;
import com.oaixdog.protocol.login.GamePatchGrayRemove;
import com.oaixdog.protocol.login.GamePatchInfo;
import com.oaixdog.protocol.login.GamePatchList;
import com.oaixdog.protocol.login.GamePatchListResult;
import com.oaixdog.protocol.login.GamePatchPublish;
import com.oaixdog.protocol.login.GamePatchRemove;
import com.oaixdog.protocol.login.GamePlatformInfo;
import com.oaixdog.protocol.login.GamePlatformList;
import com.oaixdog.protocol.login.GamePlatformListResult;
import com.oaixdog.protocol.login.GameServerInfo;
import com.oaixdog.protocol.login.GameServerList;
import com.oaixdog.protocol.login.GameServerRemove;
import com.oaixdog.protocol.login.GameServerSave;
import com.oaixdog.protocol.login.GameServerListResult;
import com.oaixdog.protocol.login.GameUserInfo;
import com.oaixdog.protocol.login.GameUserList;
import com.oaixdog.protocol.login.GameUserListResult;
import com.oaixdog.protocol.login.GameVersionInfo;
import com.oaixdog.protocol.login.GameVersionList;
import com.oaixdog.protocol.login.GameVersionListResult;
import com.oaixdog.protocol.login.GameVersionSave;
import com.zfoo.net.NetContext;
import com.zfoo.net.anno.PacketReceiver;
import com.zfoo.net.packet.common.Message;
import com.zfoo.net.router.attachment.SignalAttachment;
import com.zfoo.net.session.Session;
import com.zfoo.protocol.util.StringUtils;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * RPC entry of the login module (com.oaixdog.protocol.login): servers, versions, client patches and their gray list managed from admin.
 */
@Component
@RequiredArgsConstructor
public class GameServerController {

    private static final Logger log = LoggerFactory.getLogger(GameServerController.class);

    private final GameServerService gameServerService;
    private final VersionService versionService;
    private final PatchGrayService patchGrayService;
    private final GameUserService gameUserService;

    @PacketReceiver
    public void atGameServerList(Session session, GameServerList request, SignalAttachment attachment) {
        List<GameServerInfo> servers = new ArrayList<>();
        for (GameServer gameServer : gameServerService.listGameServers()) {
            GameServerInfo info = new GameServerInfo();
            info.setServerId(gameServer.getServerId());
            info.setServerGroup(gameServer.getServerGroup());
            info.setHost(gameServer.getHost());
            info.setPort(gameServer.getPort() == null ? 0 : gameServer.getPort());
            info.setPlatform(gameServer.getPlatform());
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
        reply(session, result, attachment);
    }

    @PacketReceiver
    public void atGamePlatformList(Session session, GamePlatformList request, SignalAttachment attachment) {
        List<GamePlatformInfo> platforms = new ArrayList<>();
        for (GamePlatform platform : GamePlatform.values()) {
            GamePlatformInfo info = new GamePlatformInfo();
            info.setCode(platform.getCode());
            info.setName(platform.getDisplayName());
            platforms.add(info);
        }
        GamePlatformListResult result = new GamePlatformListResult();
        result.setCode(1);
        result.setMessage("");
        result.setPlatforms(platforms);
        reply(session, result, attachment);
    }

    @PacketReceiver
    public void atGameVersionList(Session session, GameVersionList request, SignalAttachment attachment) {
        List<GameVersionInfo> versions = new ArrayList<>();
        for (GameVersion gameVersion : versionService.listGameVersions()) {
            versions.add(toInfo(gameVersion));
        }
        GameVersionListResult result = new GameVersionListResult();
        result.setCode(1);
        result.setMessage("");
        result.setVersions(versions);
        reply(session, result, attachment);
    }

    @PacketReceiver
    public void atGameVersionSave(Session session, GameVersionSave request, SignalAttachment attachment) {
        GameVersionInfo version = request.getVersion();
        if (version == null) {
            reply(session, Message.valueError("version is required"), attachment);
            return;
        }
        try {
            versionService.saveGameVersion(version.getPlatform(), version.getClientVersion(), version.getResourceVersion(), version.getReviewClientVersion());
            log.info("game version saved, platform={}, clientVersion={}, resourceVersion={}, reviewClientVersion={}",
                    version.getPlatform(), version.getClientVersion(), version.getResourceVersion(), version.getReviewClientVersion());
            reply(session, Message.valueSuccess(""), attachment);
        } catch (IllegalArgumentException exception) {
            reply(session, Message.valueError(exception.getMessage()), attachment);
        } catch (RuntimeException exception) {
            log.error("failed to save game version", exception);
            reply(session, Message.valueError("save failed: " + exception.getMessage()), attachment);
        }
    }

    @PacketReceiver
    public void atGameServerSave(Session session, GameServerSave request, SignalAttachment attachment) {
        GameServerInfo server = request.getServer();
        if (server == null) {
            reply(session, Message.valueError("server is required"), attachment);
            return;
        }
        try {
            gameServerService.saveGameServer(server.getServerId(), server.getServerGroup(), server.getHost(), server.getPort(), server.getPlatform(),
                    server.getSshHost(), server.getSshPort(), server.getSshUser(), server.getDeployDir());
            log.info("game server saved, serverId={}, serverGroup={}, host={}, port={}, platform={}, sshHost={}, sshPort={}, sshUser={}, deployDir={}",
                    server.getServerId(), server.getServerGroup(), server.getHost(), server.getPort(), server.getPlatform(),
                    server.getSshHost(), server.getSshPort(), server.getSshUser(), server.getDeployDir());
            reply(session, Message.valueSuccess(""), attachment);
        } catch (IllegalArgumentException exception) {
            reply(session, Message.valueError(exception.getMessage()), attachment);
        } catch (RuntimeException exception) {
            log.error("failed to save game server", exception);
            reply(session, Message.valueError("save failed: " + exception.getMessage()), attachment);
        }
    }

    @PacketReceiver
    public void atGameServerRemove(Session session, GameServerRemove request, SignalAttachment attachment) {
        try {
            gameServerService.removeGameServer(request.getServerId());
            log.info("game server removed, serverId={}", request.getServerId());
            reply(session, Message.valueSuccess(""), attachment);
        } catch (IllegalArgumentException exception) {
            reply(session, Message.valueError(exception.getMessage()), attachment);
        } catch (RuntimeException exception) {
            log.error("failed to remove game server", exception);
            reply(session, Message.valueError("remove failed: " + exception.getMessage()), attachment);
        }
    }

    @PacketReceiver
    public void atGamePatchList(Session session, GamePatchList request, SignalAttachment attachment) {
        GamePatchListResult result = new GamePatchListResult();
        try {
            List<GamePatchInfo> patches = new ArrayList<>();
            for (GamePatch patch : versionService.listPatches()) {
                GamePatchInfo info = new GamePatchInfo();
                info.setId(patch.getId());
                info.setPlatform(patch.getPlatform());
                info.setClientVersion(patch.getClientVersion());
                info.setResourceVersion(patch.getResourceVersion());
                info.setUrl(patch.getUrl());
                info.setSha256(patch.getSha256());
                info.setSize(patch.getSize());
                info.setPublished(patch.isPublished());
                info.setCreatedAt(patch.getCreatedAt().toInstant().toEpochMilli());
                patches.add(info);
            }
            result.setCode(1);
            result.setMessage("");
            result.setPatches(patches);
        } catch (RuntimeException exception) {
            log.error("failed to list patches", exception);
            result.setMessage("list failed: " + exception.getMessage());
        }
        reply(session, result, attachment);
    }

    @PacketReceiver
    public void atGamePatchAdd(Session session, GamePatchAdd request, SignalAttachment attachment) {
        GamePatchInfo patch = request.getPatch();
        if (patch == null) {
            reply(session, Message.valueError("patch is required"), attachment);
            return;
        }
        try {
            versionService.addPatch(patch.getPlatform(), patch.getClientVersion(), patch.getResourceVersion(), patch.getUrl(), patch.getSha256(), patch.getSize());
            log.info("patch added, platform={}, clientVersion={}, resourceVersion={}, url={}",
                    patch.getPlatform(), patch.getClientVersion(), patch.getResourceVersion(), patch.getUrl());
            reply(session, Message.valueSuccess(""), attachment);
        } catch (IllegalArgumentException exception) {
            reply(session, Message.valueError(exception.getMessage()), attachment);
        } catch (RuntimeException exception) {
            log.error("GamePatchAdd failed", exception);
            reply(session, Message.valueError("failed: " + exception.getMessage()), attachment);
        }
    }

    @PacketReceiver
    public void atGamePatchRemove(Session session, GamePatchRemove request, SignalAttachment attachment) {
        try {
            versionService.removePatch(request.getId());
            log.info("patch removed, id={}", request.getId());
            reply(session, Message.valueSuccess(""), attachment);
        } catch (IllegalArgumentException exception) {
            reply(session, Message.valueError(exception.getMessage()), attachment);
        } catch (RuntimeException exception) {
            log.error("GamePatchRemove failed", exception);
            reply(session, Message.valueError("failed: " + exception.getMessage()), attachment);
        }
    }

    @PacketReceiver
    public void atGamePatchPublish(Session session, GamePatchPublish request, SignalAttachment attachment) {
        try {
            versionService.publishPatch(request.getId());
            log.info("patch published, id={}", request.getId());
            reply(session, Message.valueSuccess(""), attachment);
        } catch (IllegalArgumentException exception) {
            reply(session, Message.valueError(exception.getMessage()), attachment);
        } catch (RuntimeException exception) {
            log.error("GamePatchPublish failed", exception);
            reply(session, Message.valueError("failed: " + exception.getMessage()), attachment);
        }
    }

    @PacketReceiver
    public void atGamePatchGrayList(Session session, GamePatchGrayList request, SignalAttachment attachment) {
        GamePatchGrayListResult result = new GamePatchGrayListResult();
        try {
            List<GamePatchGray> grays = patchGrayService.listGrays();
            List<Long> userIds = grays.stream().filter(gray -> GamePatchGray.TYPE_USER.equals(gray.getType())).map(gray -> Long.valueOf(gray.getValue())).toList();
            Map<String, LoginUser> users = gameUserService.listUsersById(userIds).stream().collect(Collectors.toMap(user -> String.valueOf(user.getId()), user -> user));
            List<GamePatchGrayInfo> infos = new ArrayList<>();
            for (GamePatchGray gray : grays) {
                GamePatchGrayInfo info = new GamePatchGrayInfo();
                info.setId(gray.getId());
                info.setType(gray.getType());
                info.setValue(gray.getValue());
                info.setRemark(gray.getRemark());
                LoginUser user = GamePatchGray.TYPE_USER.equals(gray.getType()) ? users.get(gray.getValue()) : null;
                info.setUserName(user == null ? "" : StringUtils.isNotBlank(user.getNickname()) ? user.getNickname() : user.getAccount());
                infos.add(info);
            }
            result.setCode(1);
            result.setMessage("");
            result.setGrays(infos);
        } catch (RuntimeException exception) {
            log.error("failed to list patch grays", exception);
            result.setMessage("list failed: " + exception.getMessage());
        }
        reply(session, result, attachment);
    }

    @PacketReceiver
    public void atGamePatchGrayAdd(Session session, GamePatchGrayAdd request, SignalAttachment attachment) {
        GamePatchGrayInfo gray = request.getGray();
        if (gray == null) {
            reply(session, Message.valueError("gray is required"), attachment);
            return;
        }
        try {
            patchGrayService.addGray(gray.getType(), gray.getValue(), gray.getRemark());
            log.info("patch gray added, type={}, value={}, remark={}", gray.getType(), gray.getValue(), gray.getRemark());
            reply(session, Message.valueSuccess(""), attachment);
        } catch (IllegalArgumentException exception) {
            reply(session, Message.valueError(exception.getMessage()), attachment);
        } catch (RuntimeException exception) {
            log.error("GamePatchGrayAdd failed", exception);
            reply(session, Message.valueError("failed: " + exception.getMessage()), attachment);
        }
    }

    @PacketReceiver
    public void atGamePatchGrayRemove(Session session, GamePatchGrayRemove request, SignalAttachment attachment) {
        try {
            patchGrayService.removeGray(request.getId());
            log.info("patch gray removed, id={}", request.getId());
            reply(session, Message.valueSuccess(""), attachment);
        } catch (IllegalArgumentException exception) {
            reply(session, Message.valueError(exception.getMessage()), attachment);
        } catch (RuntimeException exception) {
            log.error("GamePatchGrayRemove failed", exception);
            reply(session, Message.valueError("failed: " + exception.getMessage()), attachment);
        }
    }

    @PacketReceiver
    public void atGameUserList(Session session, GameUserList request, SignalAttachment attachment) {
        GameUserListResult result = new GameUserListResult();
        try {
            List<GameUserInfo> users = new ArrayList<>();
            for (LoginUser user : gameUserService.listUsers(request.getKeyword())) {
                GameUserInfo info = new GameUserInfo();
                info.setId(user.getId());
                info.setPlatform(user.getPlatform());
                info.setAccount(user.getAccount() == null ? "" : user.getAccount());
                info.setNickname(user.getNickname());
                users.add(info);
            }
            result.setCode(1);
            result.setMessage("");
            result.setUsers(users);
        } catch (RuntimeException exception) {
            log.error("failed to list users", exception);
            result.setMessage("list failed: " + exception.getMessage());
        }
        reply(session, result, attachment);
    }

    private static GameVersionInfo toInfo(GameVersion gameVersion) {
        GameVersionInfo info = new GameVersionInfo();
        info.setPlatform(gameVersion.getPlatform());
        info.setClientVersion(gameVersion.getClientVersion());
        info.setResourceVersion(gameVersion.getResourceVersion());
        info.setReviewClientVersion(gameVersion.getReviewClientVersion() == null ? "" : gameVersion.getReviewClientVersion());
        return info;
    }

    private static void reply(Session session, Object packet, SignalAttachment attachment) {
        NetContext.getRouter().send(session, packet, attachment);
    }
}
