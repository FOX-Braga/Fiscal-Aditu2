package com.fiscalaudit.api.access;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** OpenBao simulado em 127.0.0.1; credenciais fictícias. */
class OpenBaoTokensTest {
    private HttpServer server;
    private final AtomicInteger logins = new AtomicInteger();
    private final AtomicInteger status = new AtomicInteger(200);
    private final AtomicReference<String> lastBody = new AtomicReference<>();

    @AfterEach
    void stop() {
        if (server != null) server.stop(0);
    }

    private URI start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/auth/approle/login", exchange -> {
            try (exchange) {
                lastBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
                int n = logins.incrementAndGet();
                byte[] body = ("{\"auth\":{\"client_token\":\"s.token-" + n + "\",\"lease_duration\":3600}}")
                        .getBytes(StandardCharsets.UTF_8);
                if (status.get() != 200) {
                    exchange.sendResponseHeaders(status.get(), -1);
                    return;
                }
                exchange.sendResponseHeaders(200, body.length);
                exchange.getResponseBody().write(body);
            }
        });
        server.start();
        return URI.create("http://127.0.0.1:" + server.getAddress().getPort());
    }

    private static final class MovableClock extends Clock {
        Instant now = Instant.parse("2026-12-09T12:00:00Z");

        @Override
        public java.time.ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }

    @Test
    void fazLoginSozinhoGuardaEmCacheERenovaAntesDeExpirar() throws Exception {
        MovableClock clock = new MovableClock();
        var tokens = new OpenBaoTokens(start(), "", new String[] {"role-ficticio", "secret-ficticio"},
                HttpClient.newHttpClient(), clock);

        assertThat(tokens.configured()).isTrue();
        assertThat(tokens.token()).isEqualTo("s.token-1");
        assertThat(lastBody.get()).contains("\"role_id\":\"role-ficticio\"").contains("\"secret_id\":\"secret-ficticio\"");
        assertThat(tokens.token()).isEqualTo("s.token-1");
        assertThat(logins).hasValue(1);

        clock.now = clock.now.plus(Duration.ofMinutes(59));
        assertThat(tokens.token()).isEqualTo("s.token-2");

        tokens.invalidate();
        assertThat(tokens.token()).isEqualTo("s.token-3");
    }

    @Test
    void cofreSeladoOuCredencialRecusadaGeramMensagemClara() throws Exception {
        var tokens = new OpenBaoTokens(start(), "", new String[] {"r", "s"}, HttpClient.newHttpClient(), Clock.systemUTC());

        status.set(503);
        assertThatThrownBy(tokens::token).hasMessageContaining("selado");
        status.set(400);
        assertThatThrownBy(tokens::token).hasMessageContaining("recusou").hasMessageNotContaining("s\"");
    }

    @Test
    void tokenFixoContinuaFuncionandoEAusenciaDesligaRecursos() {
        assertThat(OpenBaoTokens.fixed(URI.create("http://127.0.0.1:8200"), "fixo").token()).isEqualTo("fixo");
        var none = OpenBaoTokens.fixed(URI.create("http://127.0.0.1:8200"), "");
        assertThat(none.configured()).isFalse();
        assertThatThrownBy(none::token).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void recusaOpenBaoRemotoSemTls() {
        assertThatThrownBy(() -> OpenBaoTokens.fixed(URI.create("http://cofre.exemplo.test:8200"), "x"))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
