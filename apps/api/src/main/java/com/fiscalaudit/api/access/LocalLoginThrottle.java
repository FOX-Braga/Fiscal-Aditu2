package com.fiscalaudit.api.access;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpMethod;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Limita as tentativas de login local: 10 por endereço e 80 no total, por janela de 1 minuto.
 *
 * <p>A rota é reconhecida pelo mesmo tipo de comparação que o Spring Security usa para processar o
 * login ({@link PathPatternRequestMatcher}). Comparar só o {@code servletPath} deixava o limitador
 * desligado quando o caminho do servlet vinha vazio, sem que o login deixasse de funcionar.
 */
final class LocalLoginThrottle extends OncePerRequestFilter {
    static final String LOGIN_PATH = "/api/v1/access/login";
    private static final RequestMatcher LOGIN = PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.POST, LOGIN_PATH);

    private final Map<String, Integer> attempts = new HashMap<>();
    private long windowStarted = System.nanoTime();
    private int total;

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !LOGIN.matches(request);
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
