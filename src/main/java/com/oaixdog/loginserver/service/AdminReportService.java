package com.oaixdog.loginserver.service;

import com.oaixdog.protocol.admin.ServerReport;
import com.zfoo.event.anno.EventReceiver;
import com.zfoo.net.NetContext;
import com.zfoo.net.consumer.event.ConsumerStartEvent;
import com.zfoo.net.packet.common.Message;
import com.zfoo.net.session.Session;
import com.zfoo.net.util.SessionUtils;
import com.zfoo.protocol.exception.RunException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Report the service type once each time an admin server (provider admin) connects. zfoo connects again after the admin restarts, which reports again.
 */
@Service
public class AdminReportService {

    private static final Logger log = LoggerFactory.getLogger(AdminReportService.class);

    private static final ServerReport REPORT = ServerReport.valueOf("login");

    @EventReceiver
    public void onConsumerStartEvent(ConsumerStartEvent event) {
        Session session = event.getSession();
        if (!SessionUtils.isActive(session) || !isAdmin(session)) {
            return;
        }
        String nodeId = session.getConsumerRegister().getId();
        NetContext.getRouter().asyncAsk(session, REPORT, Message.class, null)
                .notComplete(() -> log.warn("admin report failed or timed out, node={}", nodeId))
                .whenComplete(answer -> {
                    if (answer.getCode() == 1) {
                        log.info("reported to admin, node={}", nodeId);
                    } else {
                        log.error("admin rejected report, node={}, reason={}", nodeId, answer.getMessage());
                    }
                });
    }

    /**
     * zfoo matches the peer by protocol-module. A peer that accepts ServerReport is an admin server. RunException is thrown when no admin is connected.
     */
    private static boolean isAdmin(Session session) {
        try {
            return NetContext.getConsumer().findProviders(REPORT).contains(session);
        } catch (RunException e) {
            return false;
        }
    }
}
