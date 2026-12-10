package com.oaixdog.loginserver.protocol;

import com.zfoo.protocol.anno.Protocol;

@Protocol(id = 2003)
public class VersionResponse {

    private String serverClientVersion;
    private String serverResourceVersion;
    private boolean needClientUpdate;
    private boolean needResourceUpdate;
    // The patch to install. Set only when needResourceUpdate is true, otherwise empty / 0.
    private String patchUrl;
    private String patchSha256;
    private long patchSize;

    public static VersionResponse valueOf(String serverClientVersion, String serverResourceVersion, boolean needClientUpdate, boolean needResourceUpdate,
                                          String patchUrl, String patchSha256, long patchSize) {
        VersionResponse response = new VersionResponse();
        response.serverClientVersion = serverClientVersion;
        response.serverResourceVersion = serverResourceVersion;
        response.needClientUpdate = needClientUpdate;
        response.needResourceUpdate = needResourceUpdate;
        response.patchUrl = patchUrl;
        response.patchSha256 = patchSha256;
        response.patchSize = patchSize;
        return response;
    }

    public String getServerClientVersion() {
        return serverClientVersion;
    }

    public void setServerClientVersion(String serverClientVersion) {
        this.serverClientVersion = serverClientVersion;
    }

    public String getServerResourceVersion() {
        return serverResourceVersion;
    }

    public void setServerResourceVersion(String serverResourceVersion) {
        this.serverResourceVersion = serverResourceVersion;
    }

    public boolean isNeedClientUpdate() {
        return needClientUpdate;
    }

    public void setNeedClientUpdate(boolean needClientUpdate) {
        this.needClientUpdate = needClientUpdate;
    }

    public boolean isNeedResourceUpdate() {
        return needResourceUpdate;
    }

    public void setNeedResourceUpdate(boolean needResourceUpdate) {
        this.needResourceUpdate = needResourceUpdate;
    }

    public String getPatchUrl() {
        return patchUrl;
    }

    public void setPatchUrl(String patchUrl) {
        this.patchUrl = patchUrl;
    }

    public String getPatchSha256() {
        return patchSha256;
    }

    public void setPatchSha256(String patchSha256) {
        this.patchSha256 = patchSha256;
    }

    public long getPatchSize() {
        return patchSize;
    }

    public void setPatchSize(long patchSize) {
        this.patchSize = patchSize;
    }
}
