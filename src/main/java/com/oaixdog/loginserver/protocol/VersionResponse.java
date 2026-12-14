package com.oaixdog.loginserver.protocol;

import com.zfoo.protocol.anno.Protocol;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Protocol(id = 2003)
public class VersionResponse {

    private boolean needClientUpdate;
    private String patchUrl;
    private String patchSha256;
    private long patchSize;

}
