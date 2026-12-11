package com.fiscalaudit.api.access;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;

import jakarta.servlet.ServletException;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

/**
 * Força bruta no login local: o filtro limita tentativas por endereço (10 por minuto) e no total
 * (80 por minuto), antes de qualquer verificação de senha.
 */
class LocalLoginThrottleTest {

    private final LocalLoginThrottle throttle = new LocalLoginThrottle();

    @Test
    void decimaPrimeiraTentativaDoMesmoEnderecoNoMesmoMinutoEBloqueadaSemChegarAoLogin() throws Exception {
        for (int i = 1; i <= 10; i++) {
            assertThat(attempt("203.0.113.7").passed).as("tentativa %d", i).isTrue();
        }

        Result blocked = attempt("203.0.113.7");

        assertThat(blocked.passed).isFalse();
        assertThat(blocked.response.getStatus()).isEqualTo(302);
        assertThat(blocked.response.getRedirectedUrl()).isEqualTo("/?login=limite");
        assertThat(blocked.response.getHeader("Retry-After")).isEqualTo("60");
    }

    @Test
    void bloqueioDeUmEnderecoNaoAfetaOutro() throws Exception {
        for (int i = 0; i < 11; i++) {
            attempt("203.0.113.8");
        }

        assertThat(attempt("203.0.113.9").passed).isTrue();
    }

    @Test
    void ataqueDistribuidoEsbarraNoLimiteGlobalDe80PorMinuto() throws Exception {
        int passed = 0;
        for (int address = 1; address <= 20; address++) {
            for (int i = 0; i < 5; i++) {
                if (attempt("198.51.100." + address).passed) passed++;
            }
        }

        assertThat(passed).isEqualTo(80);
        assertThat(attempt("198.51.100.250").passed).isFalse();
    }

    @Test
    void somenteOPostDoLoginEContado() throws Exception {
        for (int i = 0; i < 30; i++) {
            assertThat(run("GET", "/api/v1/access/login", "203.0.113.10").passed).isTrue();
            assertThat(run("POST", "/api/v1/access/logout", "203.0.113.10").passed).isTrue();
        }

        assertThat(attempt("203.0.113.10").passed).isTrue();
    }

    @Test
    void limitaMesmoQuandoOCaminhoDoServletVemVazio() throws Exception {
        for (int i = 0; i < 10; i++) {
            assertThat(run("POST", "/api/v1/access/login", "203.0.113.11", "").passed).isTrue();
        }

        assertThat(run("POST", "/api/v1/access/login", "203.0.113.11", "").passed).isFalse();
    }

    @Test
    void variacoesDaRotaQueNaoSaoLoginNaoSaoContadas() throws Exception {
        for (int i = 0; i < 20; i++) {
            assertThat(run("POST", "/api/v1/access/login/extra", "203.0.113.12").passed).isTrue();
            assertThat(run("POST", "/api/v1/access/logins", "203.0.113.12").passed).isTrue();
        }

        assertThat(attempt("203.0.113.12").passed).isTrue();
    }

    private Result attempt(String address) throws ServletException, IOException {
        return run("POST", "/api/v1/access/login", address);
    }

    private Result run(String method, String path, String address) throws ServletException, IOException {
        return run(method, path, address, path);
    }

    private Result run(String method, String path, String address, String servletPath) throws ServletException, IOException {
        var request = new MockHttpServletRequest(method, path);
        request.setServletPath(servletPath);
        request.setRemoteAddr(address);
        var response = new MockHttpServletResponse();
        var chain = new MockFilterChain();
        throttle.doFilter(request, response, chain);
        return new Result(chain.getRequest() != null, response);
    }

    private record Result(boolean passed, MockHttpServletResponse response) {}
}
