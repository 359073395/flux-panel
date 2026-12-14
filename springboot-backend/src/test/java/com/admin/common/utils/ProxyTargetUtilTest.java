package com.admin.common.utils;

import com.admin.entity.Forward;
import com.admin.entity.Tunnel;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ProxyTargetUtilTest {

    @Test
    void testParseSocks5AndHttpWithSpecialCharsInPassword() {
        ProxyTargetUtil.ProxyTarget t1 = ProxyTargetUtil.parseProxyEntry("socks5://user1:p@ss:w,ord@1.2.3.4:1080");
        assertEquals("socks5", t1.getProtocol());
        assertEquals("1.2.3.4", t1.getHost());
        assertEquals(1080, t1.getPort());
        assertEquals("user1", t1.getUsername());
        assertEquals("p@ss:w,ord", t1.getPassword());

        String normalized = ProxyTargetUtil.normalizeProxyRemoteAddr("socks5://user1:p@ss:w,ord@1.2.3.4:1080,http://u2:p2@example.com:8080");
        List<ProxyTargetUtil.ProxyTarget> roundTrip = ProxyTargetUtil.parseProxyList(normalized);
        assertEquals(2, roundTrip.size());
        assertEquals("p@ss:w,ord", roundTrip.get(0).getPassword());
        assertEquals("http", roundTrip.get(1).getProtocol());
        assertEquals("example.com:8080", roundTrip.get(1).getHostPort());
    }

    @Test
    void testParseColonSeparatedAndIpv6Formats() {
        ProxyTargetUtil.ProxyTarget t1 = ProxyTargetUtil.parseProxyEntry("45.12.34.56:1080:myuser:mypass");
        assertEquals("socks5", t1.getProtocol());
        assertEquals("45.12.34.56:1080", t1.getHostPort());
        assertEquals("myuser", t1.getUsername());
        assertEquals("mypass", t1.getPassword());

        ProxyTargetUtil.ProxyTarget t2 = ProxyTargetUtil.parseProxyEntry("http://[2001:db8::1]:8080");
        assertEquals("http", t2.getProtocol());
        assertEquals("2001:db8::1", t2.getHost());
        assertEquals("[2001:db8::1]:8080", t2.getHostPort());
        assertNull(t2.getUsername());

        assertEquals("1.2.3.4", ProxyTargetUtil.extractHost("socks5://u:p@1.2.3.4:1080"));
        assertEquals(1080, ProxyTargetUtil.extractPort("socks5://u:p@1.2.3.4:1080"));
    }

    @Test
    void testNormalizeInProtocol() {
        assertEquals("socks5", GostUtil.normalizeInProtocol("socks5"));
        assertEquals("http", GostUtil.normalizeInProtocol("http"));
        assertEquals("auto", GostUtil.normalizeInProtocol("auto"));
        assertEquals("auto", GostUtil.normalizeInProtocol(null));
    }

    @Test
    void testIsProxyMode() {
        Forward f = new Forward();
        assertFalse(GostUtil.isProxyMode(f));
        f.setForwardType(1);
        assertTrue(GostUtil.isProxyMode(f));
        Tunnel t = new Tunnel();
        t.setType(1);
        assertNotNull(t);
    }
}
