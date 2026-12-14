package com.oaixdog.loginserver.config;

import com.oaixdog.loginserver.util.ClientIpUtils;
import com.zfoo.net.router.Router;
import com.zfoo.net.task.PacketReceiverTask;
import com.zfoo.protocol.util.JsonUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * zfoo's Router with one log line for every request before it reaches its @PacketReceiver.
 * Replaces zfoo's Router through the bean of the same name in conf/config.xml.
 */
public class LogRouter extends Router {

    private static final Logger log = LoggerFactory.getLogger(LogRouter.class);

    @Override
    public void atReceiver(PacketReceiverTask task) {
        log.info("receive {} ip={} {}", task.getPacket().getClass().getSimpleName(), ClientIpUtils.getClientIp(task.getSession(), task.getAttachment()), JsonUtils.object2String(task.getPacket()));
        super.atReceiver(task);
    }
}
