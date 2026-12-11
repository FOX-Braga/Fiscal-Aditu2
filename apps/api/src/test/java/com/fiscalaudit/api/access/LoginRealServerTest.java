package com.fiscalaudit.api.access;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/**
 * Login local no servidor real (Tomcat embutido, porta aleatória), sem MockMvc. Verifica a fixação
 * de sessão (o cookie emitido antes do login não vale depois dele) e o limitador de força bruta.
 *
 * <p>O cliente HTTP trata os cookies manualmente, como um atacante faria ao plantar um cookie.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "FA_ACCESS_ORIGIN=http://127.0.0.1:5174",
        "FA_OIDC_CLIENT_SECRET=segredo-de-teste",
        "FA_OIDC_ISSUER=http://idp.test/realms/fiscal-audit",
        "FA_SESSION_SECURE=false",
})
@ActiveProfiles("identity")
@Import(IdentitySecurityTest.OfflineProvider.class)
class LoginRealServerTest {

    private static final UUID OPERATOR = UUID.fromString("ae3b40fb-b096-49be-9b1b-bdc106ae8e55");
    private static final String PASSWORD = "senha-ficticia-do-teste";

    @LocalServerPort
    private int port;

    @Autowired
    private PasswordEncoder passwords;

    @MockitoBean
    private AccessStore store;

    @MockitoBean
    private CompanyAudits audits;

    @MockitoBean
    private CompanyCertificates certificates;

    @MockitoBean
    private AuditAutomation automation;

    private final HttpClient http = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build();

    @Test
    void cookieDeSessaoPlantadoAntesDoLoginNaoDaAcessoDepoisDele() throws Exception {
        when(store.credential("operador")).thenReturn(Optional.of(
                new AccessStore.Credential(OPERATOR, "operador", passwords.encode(PASSWORD))));
        when(store.hasUser(OPERATOR)).thenReturn(true);

        // 1. O atacante abre a tela de login e obtém um cookie de sessão anônimo, que planta na vítima.
        HttpResponse<String> form = http.send(HttpRequest.newBuilder(uri("/api/v1/access/login")).GET().build(),
                HttpResponse.BodyHandlers.ofString());
        String planted = sessionCookie(form).orElseThrow();
        String csrf = form.body().replaceAll(".*\"csrfToken\":\"([^\"]+)\".*", "$1");

        // 2. A vítima faz login usando o cookie plantado.
        String body = "username=operador&password=" + URLEncoder.encode(PASSWORD, StandardCharsets.UTF_8)
                + "&_csrf=" + URLEncoder.encode(csrf, StandardCharsets.UTF_8);
        HttpResponse<String> login = http.send(HttpRequest.newBuilder(uri("/api/v1/access/login"))
                        .header("Content-Type", "application/x-www-form-urlencoded")
                        .header("Cookie", planted)
                        .POST(HttpRequest.BodyPublishers.ofString(body)).build(),
                HttpResponse.BodyHandlers.ofString());
        assertThat(login.statusCode()).isEqualTo(302);
        assertThat(login.headers().firstValue("Location")).hasValue("http://127.0.0.1:5174/");
        String issued = sessionCookie(login).orElse(planted);

        // 3. O cookie plantado não pode abrir a sessão da vítima; o novo cookie, sim.
        assertThat(issued).as("o login deve emitir um novo identificador de sessão").isNotEqualTo(planted);
        assertThat(status("/api/v1/access/session", planted)).isEqualTo(401);
        assertThat(status("/api/v1/access/session", issued)).isEqualTo(200);
    }

    @Test
    void forcaBrutaNoServidorRealEBloqueadaNaDecimaPrimeiraTentativa() throws Exception {
        HttpResponse<String> form = http.send(HttpRequest.newBuilder(uri("/api/v1/access/login")).GET().build(),
                HttpResponse.BodyHandlers.ofString());
        String cookie = sessionCookie(form).orElseThrow();
        String csrf = form.body().replaceAll(".*\"csrfToken\":\"([^\"]+)\".*", "$1");
        List<String> locations = new ArrayList<>();
        for (int i = 1; i <= 11; i++) {
            String body = "username=alvo-inexistente&password=tentativa-" + i
                    + "&_csrf=" + URLEncoder.encode(csrf, StandardCharsets.UTF_8);
            HttpResponse<Void> attempt = http.send(HttpRequest.newBuilder(uri("/api/v1/access/login"))
                            .header("Content-Type", "application/x-www-form-urlencoded").header("Cookie", cookie)
                            .POST(HttpRequest.BodyPublishers.ofString(body)).build(),
                    HttpResponse.BodyHandlers.discarding());
            locations.add(attempt.headers().firstValue("Location").orElse("") + " " + attempt.headers().firstValue("Retry-After").orElse(""));
        }

        // Os testes desta classe partilham o endereço 127.0.0.1: o login do outro teste pode já ter contado.
        int blocked = locations.indexOf("/?login=limite 60");
        assertThat(blocked).as("respostas: %s", locations).isBetween(9, 10);
        assertThat(locations.subList(0, blocked)).allMatch(location -> location.startsWith("http://127.0.0.1:5174/?login=erro"));
        assertThat(locations.subList(blocked, locations.size())).allMatch("/?login=limite 60"::equals);
    }

    private int status(String path, String cookie) throws Exception {
        return http.send(HttpRequest.newBuilder(uri(path)).header("Cookie", cookie).GET().build(),
                HttpResponse.BodyHandlers.discarding()).statusCode();
    }

    private URI uri(String path) {
        return URI.create("http://127.0.0.1:" + port + path);
    }

    private static Optional<String> sessionCookie(HttpResponse<?> response) {
        return response.headers().allValues("Set-Cookie").stream()
                .filter(value -> value.startsWith("FA_SESSION="))
                .map(value -> value.substring(0, value.indexOf(';')))
                .findFirst();
    }
}
