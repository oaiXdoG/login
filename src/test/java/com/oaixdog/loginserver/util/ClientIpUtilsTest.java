package com.oaixdog.loginserver.util;

import com.zfoo.net.router.attachment.HttpAttachment;
import com.zfoo.net.session.Session;
import com.zfoo.net.util.SessionUtils;
import io.netty.buffer.Unpooled;
import io.netty.channel.embedded.EmbeddedChannel;
import io.netty.handler.codec.http.DefaultFullHttpRequest;
import io.netty.handler.codec.http.DefaultHttpHeadersFactory;
import io.netty.handler.codec.http.FullHttpRequest;
import io.netty.handler.codec.http.HttpMethod;
import io.netty.handler.codec.http.HttpResponseStatus;
import io.netty.handler.codec.http.HttpVersion;
import org.junit.jupiter.api.Test;

import java.net.InetSocketAddress;
import java.net.SocketAddress;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ClientIpUtilsTest {

    @Test
    void shouldPreferFirstNonEmptyIpFromXForwardedFor() {
        Session session = sessionWithRemoteIp("127.0.0.1");
        FullHttpRequest request = newRequest();
        request.headers().set("X-Forwarded-For", "203.0.113.195, 70.41.3.18, 150.172.238.178");
        request.headers().set("X-Real-IP", "198.51.100.1");
        HttpAttachment attachment = HttpAttachment.valueOf(request, HttpResponseStatus.OK);

        assertEquals("203.0.113.195", ClientIpUtils.getClientIp(session, attachment));
    }

    @Test
    void shouldSkipEmptySegmentsAndTrimInXForwardedFor() {
        Session session = sessionWithRemoteIp("127.0.0.1");
        FullHttpRequest request = newUnvalidatedRequest();
        request.headers().set("X-Forwarded-For", " ,  , 203.0.113.10 , 10.0.0.1 ");
        HttpAttachment attachment = HttpAttachment.valueOf(request, HttpResponseStatus.OK);

        assertEquals("203.0.113.10", ClientIpUtils.getClientIp(session, attachment));
    }

    @Test
    void shouldSupportMultipleXForwardedForHeadersInOrder() {
        Session session = sessionWithRemoteIp("127.0.0.1");
        FullHttpRequest request = newUnvalidatedRequest();
        request.headers().add("X-Forwarded-For", " , ");
        request.headers().add("x-forwarded-for", " 203.0.113.20 , 10.0.0.2 ");
        request.headers().add("X-FORWARDED-FOR", "198.51.100.9");
        HttpAttachment attachment = HttpAttachment.valueOf(request, HttpResponseStatus.OK);

        assertEquals("203.0.113.20", ClientIpUtils.getClientIp(session, attachment));
    }

    @Test
    void shouldMatchHeaderNamesCaseInsensitively() {
        Session session = sessionWithRemoteIp("127.0.0.1");

        FullHttpRequest lowerXff = newRequest();
        lowerXff.headers().set("x-forwarded-for", "203.0.113.30, 10.0.0.1");
        assertEquals("203.0.113.30", ClientIpUtils.getClientIp(session, HttpAttachment.valueOf(lowerXff, HttpResponseStatus.OK)));

        FullHttpRequest upperXff = newRequest();
        upperXff.headers().set("X-FORWARDED-FOR", "203.0.113.31");
        assertEquals("203.0.113.31", ClientIpUtils.getClientIp(session, HttpAttachment.valueOf(upperXff, HttpResponseStatus.OK)));

        FullHttpRequest lowerRealIp = newRequest();
        lowerRealIp.headers().set("x-real-ip", "198.51.100.32");
        assertEquals("198.51.100.32", ClientIpUtils.getClientIp(session, HttpAttachment.valueOf(lowerRealIp, HttpResponseStatus.OK)));

        FullHttpRequest upperRealIp = newRequest();
        upperRealIp.headers().set("X-REAL-IP", "198.51.100.33");
        assertEquals("198.51.100.33", ClientIpUtils.getClientIp(session, HttpAttachment.valueOf(upperRealIp, HttpResponseStatus.OK)));
    }

    @Test
    void shouldFallbackToXRealIpWhenXForwardedForMissingOrBlank() {
        Session session = sessionWithRemoteIp("127.0.0.1");

        FullHttpRequest withoutXff = newUnvalidatedRequest();
        withoutXff.headers().set("X-Real-IP", " 198.51.100.5 ");
        assertEquals("198.51.100.5", ClientIpUtils.getClientIp(session, HttpAttachment.valueOf(withoutXff, HttpResponseStatus.OK)));

        FullHttpRequest blankXff = newUnvalidatedRequest();
        blankXff.headers().set("X-Forwarded-For", " ,   , ");
        blankXff.headers().set("X-Real-IP", "198.51.100.6");
        assertEquals("198.51.100.6", ClientIpUtils.getClientIp(session, HttpAttachment.valueOf(blankXff, HttpResponseStatus.OK)));
    }

    @Test
    void shouldFallbackToDirectRemoteAddressWhenNoProxyHeaders() {
        Session session = sessionWithRemoteIp("10.20.30.40");
        String expected = SessionUtils.toIp(session);
        assertEquals("10.20.30.40", expected);

        FullHttpRequest noHeaders = newRequest();
        assertEquals(expected, ClientIpUtils.getClientIp(session, HttpAttachment.valueOf(noHeaders, HttpResponseStatus.OK)));

        FullHttpRequest blankHeaders = newUnvalidatedRequest();
        blankHeaders.headers().set("X-Forwarded-For", " , ");
        blankHeaders.headers().set("X-Real-IP", "   ");
        assertEquals(expected, ClientIpUtils.getClientIp(session, HttpAttachment.valueOf(blankHeaders, HttpResponseStatus.OK)));
    }

    @Test
    void shouldFallbackToDirectRemoteAddressForNullOrNonHttpAttachment() {
        Session session = sessionWithRemoteIp("10.20.30.41");
        String expected = SessionUtils.toIp(session);

        assertEquals(expected, ClientIpUtils.getClientIp(session, (Object) null));
        assertEquals(expected, ClientIpUtils.getClientIp(session, "rpc-attachment"));
        assertEquals(expected, ClientIpUtils.getClientIp(session, new HttpAttachment()));
        assertEquals("", ClientIpUtils.getClientIp(null, (HttpAttachment) null));
    }

    private static FullHttpRequest newRequest() {
        return new DefaultFullHttpRequest(HttpVersion.HTTP_1_1, HttpMethod.POST, "/api/login");
    }

    private static FullHttpRequest newUnvalidatedRequest() {
        DefaultHttpHeadersFactory factory = DefaultHttpHeadersFactory.headersFactory().withValidation(false);
        return new DefaultFullHttpRequest(
                HttpVersion.HTTP_1_1,
                HttpMethod.POST,
                "/api/login",
                Unpooled.EMPTY_BUFFER,
                factory.newHeaders(),
                factory.newHeaders());
    }

    private static Session sessionWithRemoteIp(String ip) {
        EmbeddedChannel channel = new EmbeddedChannel() {
            @Override
            public SocketAddress remoteAddress() {
                return new InetSocketAddress(ip, 54321);
            }
        };
        return new Session(channel);
    }
}
