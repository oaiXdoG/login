package com.oaixdog.loginserver.service;

import com.oaixdog.protocol.log.EventReport;
import com.zfoo.net.NetContext;
import com.zfoo.protocol.util.JsonUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Event log: send EventReport to the log service (provider log) as a consumer, with no reply.
 * Fields must match that event's definition in log (an extra field fails the whole import). See AGENTS.md in the log project. Null values are omitted.
 * A failed report (log is not connected, and so on) is only logged and does not affect the business call.
 */
@Service
public class EventReportService {

    private static final Logger log = LoggerFactory.getLogger(EventReportService.class);

    /**
     * @param fields key, value, key, value, and so on. time (report time, epoch millis) is added.
     */
    public void report(String event, Object... fields) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("time", System.currentTimeMillis());
        for (int i = 0; i + 1 < fields.length; i += 2) {
            if (fields[i + 1] != null) {
                data.put((String) fields[i], fields[i + 1]);
            }
        }
        String json = JsonUtils.object2String(data);
        try {
            NetContext.getConsumer().send(EventReport.valueOf(event, json), null);
        } catch (RuntimeException e) {
            log.warn("event report failed, event={}, data={}, reason={}", event, json, e.getMessage());
        }
    }
}
