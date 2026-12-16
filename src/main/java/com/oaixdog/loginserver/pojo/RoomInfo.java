package com.oaixdog.loginserver.pojo;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** 直播间信息，以 JSON 存入 Redis，key 是 RedisKey.ROOM_SERVER_KEY 加 roomId，回调服按 roomId 读取 */
@Getter
@Setter
@NoArgsConstructor
public class RoomInfo {

    private int serverId;
    private String anchorOpenId;

    public RoomInfo(int serverId, String anchorOpenId) {
        this.serverId = serverId;
        this.anchorOpenId = anchorOpenId;
    }

    public static RoomInfo valueOf(int serverId, String anchorOpenId) {
        return new RoomInfo(serverId, anchorOpenId);
    }

}
