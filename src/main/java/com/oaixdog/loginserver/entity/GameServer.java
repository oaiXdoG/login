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

    @TableId(type = IdType.INPUT)
    private Integer serverId;
    private String serverGroup;
    private String host;
    private Integer port;
    private String platform;
    private OffsetDateTime createdAt;
    private OffsetDateTime updatedAt;

}
