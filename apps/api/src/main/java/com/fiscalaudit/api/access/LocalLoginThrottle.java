package com.fiscalaudit.api.access;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.filter.OncePerRequestFilter;

final class LocalLoginThrottle extends OncePerRequestFilter {
    private final Map<String, Integer> attempts = new HashMap<>();
    private long windowStarted = System.nanoTime();
    private int total;

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !"POST".equals(request.getMethod()) || !"/api/v1/access/login".equals(request.getServletPath());
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws IOException, ServletException {
        if (allow(request.getRemoteAddr())) {
            chain.doFilter(request, response);
        } else {
            response.setHeader("Retry-After", "60");
            response.sendRedirect("/?login=limite");
        }
    }

    private synchronized boolean allow(String address) {
        long now = System.nanoTime();
        if (now - windowStarted >= TimeUnit.MINUTES.toNanos(1)) {
            attempts.clear();
            total = 0;
            windowStarted = now;
        }
        int previous = attempts.getOrDefault(address, 0);
        if (total >= 80 || previous >= 10) return false;
        attempts.put(address, previous + 1);
        total++;
        return true;
    }
}
