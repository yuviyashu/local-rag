package com.yuvaraj.rag;

import java.io.IOException;
import java.net.URI;
import java.util.Set;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Listening on 127.0.0.1 keeps other computers out, but any website open in the user's browser can
 * still send requests to http://127.0.0.1:8765. This filter blocks the two ways a website could
 * abuse that:
 *
 * 1. DNS rebinding: an attacker's domain is pointed at 127.0.0.1 so their page becomes "same origin"
 *    and can read answers. Only requests addressed to a local host name are accepted.
 * 2. Cross-site requests: a page posts a file upload or other change straight to the app.
 *    Requests that change data must come from the app's own page (or have no Origin, like curl).
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class LocalOnlyFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(LocalOnlyFilter.class);

    static final Set<String> LOCAL_HOSTS = Set.of("127.0.0.1", "localhost", "[::1]", "::1");

    private static final Set<String> SAFE_METHODS = Set.of("GET", "HEAD", "OPTIONS");

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        if (!isLocalHost(request.getServerName())) {
            reject(response, request, "host " + request.getServerName());
            return;
        }
        if (!SAFE_METHODS.contains(request.getMethod()) && !isOwnOrigin(request.getHeader("Origin"), request)) {
            reject(response, request, "origin " + request.getHeader("Origin"));
            return;
        }
        chain.doFilter(request, response);
    }

    static boolean isLocalHost(String host) {
        return host != null && LOCAL_HOSTS.contains(host.toLowerCase());
    }

    /** No Origin = not sent by a web page (curl, scripts on this machine); otherwise it must be this app. */
    static boolean isOwnOrigin(String origin, HttpServletRequest request) {
        if (origin == null) {
            return true;
        }
        try {
            URI uri = URI.create(origin);
            return "http".equals(uri.getScheme())
                    && isLocalHost(uri.getHost())
                    && uri.getPort() == request.getLocalPort();
        } catch (IllegalArgumentException e) {
            return false; // includes Origin: null from sandboxed pages and file:// URLs
        }
    }

    private static void reject(HttpServletResponse response, HttpServletRequest request, String reason)
            throws IOException {
        log.warn("Blocked {} {} from a web page that isn't this app ({})",
                request.getMethod(), request.getRequestURI(), reason);
        response.sendError(HttpServletResponse.SC_FORBIDDEN, "Requests must come from Local RAG itself");
    }
}
