package com.oaixdog.loginserver.pojo.douyin;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

@JsonIgnoreProperties(ignoreUnknown = true)
public class DouyinLiveDataTaskData {
    @JsonProperty("task_id")
    public String taskId;
}
