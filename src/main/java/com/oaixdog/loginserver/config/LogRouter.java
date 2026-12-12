package com.oaixdog.loginserver.config;

import com.zfoo.net.router.Router;
import com.zfoo.net.task.PacketReceiverTask;
import com.zfoo.net.util.SessionUtils;
import com.zfoo.protocol.util.JsonUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.regex.Pattern;

/**
 * zfoo's Router with one log line for every request before it reaches its @PacketReceiver: the HTTP APIs and the admin RPCs.
 * Replaces zfoo's Router through the bean of the same name in conf/config.xml.
 */
public class LogRouter extends Router {

    private static final Logger log = LoggerFactory.getLogger(LogRouter.class);

    // "token":"<value>": keep the first 6 characters of the Douyin startup token, hide the rest.
    private static final Pattern TOKEN = Pattern.compile("(\"token\":\"[^\"]{0,6})[^\"]*\"");

    @Override
    public void atReceiver(PacketReceiverTask task) {
        Object packet = task.getPacket();
        String json = TOKEN.matcher(JsonUtils.object2String(packet)).replaceAll("$1***\"");
        log.info("receive {} ip={} {}", packet.getClass().getSimpleName(), SessionUtils.toIp(task.getSession()), json);
        super.atReceiver(task);
    }
}
