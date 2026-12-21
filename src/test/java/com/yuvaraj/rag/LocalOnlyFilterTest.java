package com.yuvaraj.rag;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class LocalOnlyFilterTest {

    private final LocalOnlyFilter filter = new LocalOnlyFilter();

    private int status(String method, String host, String origin) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest(method, "/api/ingest");
        request.setServerName(host);
        request.setLocalPort(8765);
        if (origin != null) {
            request.addHeader("Origin", origin);
        }
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(request, response, new MockFilterChain());
        return response.getStatus();
    }

    @Test
    void allowsTheAppItself() throws Exception {
        assertThat(status("GET", "127.0.0.1", null)).isEqualTo(200);
        assertThat(status("POST", "127.0.0.1", "http://127.0.0.1:8765")).isEqualTo(200);
        assertThat(status("POST", "localhost", "http://localhost:8765")).isEqualTo(200);
    }

    @Test
    void allowsLocalToolsWithoutAnOrigin() throws Exception {
        assertThat(status("POST", "127.0.0.1", null)).isEqualTo(200); // curl, scripts
    }

    @Test
    void blocksDnsRebinding() throws Exception {
        assertThat(status("GET", "attacker.example", null)).isEqualTo(403);
        assertThat(status("POST", "attacker.example", "http://attacker.example:8765")).isEqualTo(403);
    }

    @Test
    void blocksChangesFromOtherWebsites() throws Exception {
        assertThat(status("POST", "127.0.0.1", "https://attacker.example")).isEqualTo(403);
        assertThat(status("DELETE", "127.0.0.1", "https://attacker.example")).isEqualTo(403);
        assertThat(status("POST", "127.0.0.1", "null")).isEqualTo(403);              // sandboxed page, file://
        assertThat(status("POST", "127.0.0.1", "http://localhost:3000")).isEqualTo(403); // another local site
    }

    @Test
    void readsFromOtherWebsitesAreLeftToTheBrowsersSameOriginRule() throws Exception {
        // A GET can't change anything, and without CORS headers the other site can't read the response
        assertThat(status("GET", "127.0.0.1", "https://attacker.example")).isEqualTo(200);
    }
}
