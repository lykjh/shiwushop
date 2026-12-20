package com.shiwushop.unit.auth;

import com.shiwushop.common.auth.BrowserFlow;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.time.Clock;
import java.util.Base64;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class BrowserFlowTest {
    @Test
    void recognizesOnlyOneUnambiguousBrowserCookie() {
        var flow = new BrowserFlow(Clock.systemUTC(), Base64.getEncoder().encodeToString(new byte[32]), true);
        var response = new MockHttpServletResponse();
        var empty = new MockHttpServletRequest();
        flow.identify(empty);
        assertNull(BrowserFlow.currentId(empty));
        String id = flow.getOrCreate(empty, response);
        String header = response.getHeader("Set-Cookie");
        var cookie = new Cookie(BrowserFlow.COOKIE, header.substring(header.indexOf('=') + 1, header.indexOf(';')));
        var ignored = new Cookie("other", "unrelated");
        var single = new MockHttpServletRequest();
        single.setCookies(ignored, cookie);
        flow.identify(single);
        assertEquals(id, BrowserFlow.currentId(single));
        var ambiguous = new MockHttpServletRequest();
        ambiguous.setCookies(cookie, ignored, cookie);
        flow.identify(ambiguous);
        assertNull(BrowserFlow.currentId(ambiguous));
    }
}
