package com.docshare.guard.auth;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class BrowserDeviceTest {
    @Test
    void replacesMalformedValuesAndPreservesValidIdentifier() {
        var device = BrowserDevice.fromCookie(null);
        assertNotEquals(device, BrowserDevice.fromCookie("invalid"));
        assertEquals(device, BrowserDevice.fromCookie(device.key()));
        assertFalse(device.toString().contains(device.key()));
        var cookie = device.cookie(true);
        assertTrue(cookie.isHttpOnly());
        assertTrue(cookie.isSecure());
        assertEquals("Strict", cookie.getSameSite());
    }
}
