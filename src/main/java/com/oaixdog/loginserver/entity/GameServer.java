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

    @TableId(type = IdType.AUTO)
    private Long id;
    private Integer serverId;
    private Integer serverType;
    private Integer platform;
    private String host;
    private Integer port;
    private String sshHost;
    private Integer sshPort;
    private String sshUser;
    private String deployDir;
    private OffsetDateTime createdAt;
    private OffsetDateTime updatedAt;

}
