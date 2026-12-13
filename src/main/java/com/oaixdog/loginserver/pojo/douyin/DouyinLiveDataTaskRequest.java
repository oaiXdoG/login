package com.oaixdog.loginserver.pojo.douyin;

import com.fasterxml.jackson.annotation.JsonProperty;

public class DouyinLiveDataTaskRequest {
    public String roomid;
    public String appid;
    @JsonProperty("msg_type")
    public String messageType;

    public DouyinLiveDataTaskRequest() {
    }

    public DouyinLiveDataTaskRequest(String roomId, String appId, String messageType) {
        this.roomid = roomId;
        this.appid = appId;
        this.messageType = messageType;
    }
}
