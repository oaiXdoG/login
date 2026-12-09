package com.oaixdog.loginserver.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Getter;
import lombok.Setter;

import java.time.OffsetDateTime;

@Setter
@Getter
@TableName("game_server")
public class GameServer {

    public static final String GROUP_ONLINE = "online";
    public static final String GROUP_REVIEW = "review";

    // Row key only. Servers are identified by serverId everywhere in login.
    @TableId(type = IdType.AUTO)
    private Long id;
    // Business number, assigned by hand, unique.
    private Integer serverId;
    private String serverGroup;
    private String host;
    private Integer port;
    private String platform;
    private String sshHost;
    private Integer sshPort;
    private String sshUser;
    private String deployDir;
    private OffsetDateTime createdAt;
    private OffsetDateTime updatedAt;

}
