package com.oaixdog.loginserver.protocol;

import com.zfoo.protocol.anno.Protocol;
import lombok.Getter;
import lombok.Setter;

@Setter
@Getter
@Protocol(id = 2001)
public class VersionRequest {

    // Optional; blank means douyin.
    private String platform;
    private String clientVersion;
    private String resourceVersion;

}
