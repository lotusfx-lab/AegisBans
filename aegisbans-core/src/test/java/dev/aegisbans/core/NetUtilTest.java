package dev.aegisbans.core;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class NetUtilTest {

    @Test
    void ipv4AndIpv6Detection() {
        assertTrue(NetUtil.isIp("1.2.3.4"));
        assertTrue(NetUtil.isIp("::1"));
        assertTrue(NetUtil.isIp("2001:db8::1"));
        assertFalse(NetUtil.isIp("::::"), "malformed IPv6 rejected");
        assertFalse(NetUtil.isIp("Notch"));
        assertFalse(NetUtil.isIp("a:b:c:d:e:f:g:h"));
    }

    @Test
    void ipv6IsNormalizedToExpandedForm() {
        assertEquals("0:0:0:0:0:0:0:1", NetUtil.normalizeIp("::1"));
        assertEquals("2001:db8:0:0:0:0:0:1", NetUtil.normalizeIp("2001:db8::1"));
    }

    @Test
    void validIpv4Unchanged() {
        assertEquals("1.2.3.4", NetUtil.normalizeIp("1.2.3.4"));
        assertEquals("1.2.3.4", NetUtil.normalizeIp(" 1.2.3.4 ".trim()));
    }

    @Test
    void invalidValuesAreReturnedUnchanged() {
        assertEquals("Notch", NetUtil.normalizeIp("Notch"));
        assertEquals("::::", NetUtil.normalizeIp("::::"));
    }
}
