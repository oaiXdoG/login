package com.oaixdog.loginserver.pojo.douyin;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

@JsonIgnoreProperties(ignoreUnknown = true)
public class DouyinLiveDataTaskResponse {
    @JsonProperty("err_no")
    public long errNo;
    @JsonProperty("err_msg")
    public String errMsg;
    public DouyinLiveDataTaskData data;
}
