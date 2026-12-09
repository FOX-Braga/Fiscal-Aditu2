package com.fiscalaudit.api.access;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Objects;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Tokens do OpenBao para a aplicação, sem digitação humana.
 *
 * <p>Ordem de preferência: AppRole ({@code FA_BAO_ROLE_ID}/{@code FA_BAO_SECRET_ID} ou o arquivo
 * {@code FA_BAO_APPROLE_FILE}, criado por {@code Initialize-OpenBaoAppRole.ps1}); depois um token fixo
 * ({@code FA_BAO_TOKEN}), mantido só por compatibilidade. Com AppRole, a API faz login sozinha, guarda o token
 * de curta duração em memória e faz novo login antes de ele expirar ou após HTTP 403.
 */
@Service
@Profile("identity")
class OpenBaoTokens {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final Duration MARGIN = Duration.ofMinutes(2);

    private final URI address;
    private final String fixedToken;
    private final String roleId;
    private final String secretId;
    private final HttpClient http;
    private final Clock clock;
    private String cached;
    private Instant expiresAt = Instant.MIN;

    @Autowired
    OpenBaoTokens(@Value("${OPENBAO_ADDR:http://127.0.0.1:8200}") URI address,
                  @Value("${FA_BAO_TOKEN:}") String fixedToken,
                  @Value("${FA_BAO_ROLE_ID:}") String roleId,
                  @Value("${FA_BAO_SECRET_ID:}") String secretId,
                  @Value("${FA_BAO_APPROLE_FILE:${user.home}/FiscalAudit/openbao-approle.json}") Path approleFile) {
        this(address, fixedToken, credentials(roleId, secretId, approleFile),
                HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).connectTimeout(Duration.ofSeconds(3)).build(),
                Clock.systemUTC());
    }

    OpenBaoTokens(URI address, String fixedToken, String[] approle, HttpClient http, Clock clock) {
        this.address = Objects.requireNonNull(address, "address");
        if (!("https".equals(address.getScheme())
                || "http".equals(address.getScheme()) && isLocal(address.getHost()))) {
            throw new IllegalArgumentException("OPENBAO_ADDR deve usar HTTPS, ou HTTP apenas em 127.0.0.1 ou na rede interna do Compose.");
        }
        this.fixedToken = fixedToken == null ? "" : fixedToken.trim();
        this.roleId = approle == null ? "" : approle[0];
        this.secretId = approle == null ? "" : approle[1];
        this.http = http;
        this.clock = clock;
    }

    static OpenBaoTokens fixed(URI address, String token) {
        return new OpenBaoTokens(address, token, null, HttpClient.newHttpClient(), Clock.systemUTC());
    }

    URI address() {
        return address;
    }

    boolean configured() {
        return usesAppRole() || !fixedToken.isEmpty();
    }

    boolean usesAppRole() {
        return !roleId.isEmpty() && !secretId.isEmpty();
    }

    /** Token válido no momento. Lança {@link IllegalStateException} se o OpenBao recusar ou estiver selado. */
    synchronized String token() {
        if (!usesAppRole()) {
            if (fixedToken.isEmpty()) throw new IllegalStateException("OpenBao não configurado para a aplicação.");
            return fixedToken;
        }
        if (cached != null && clock.instant().isBefore(expiresAt.minus(MARGIN))) return cached;
        return login();
    }

    /** Descarta o token em cache, por exemplo depois de HTTP 403. */
    synchronized void invalidate() {
        cached = null;
        expiresAt = Instant.MIN;
    }

    private String login() {
        try {
            String body = JSON.writeValueAsString(Map.of("role_id", roleId, "secret_id", secretId));
            HttpResponse<String> response = http.send(HttpRequest.newBuilder(address.resolve("/v1/auth/approle/login"))
                    .timeout(Duration.ofSeconds(5))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                    .build(), HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() == 503) {
                throw new IllegalStateException("O OpenBao está selado: desbloqueie o cofre.");
            }
            if (response.statusCode() != 200) {
                throw new IllegalStateException("O OpenBao recusou o login da aplicação (HTTP " + response.statusCode() + ").");
            }
            JsonNode auth = JSON.readTree(response.body()).required("auth");
            cached = auth.required("client_token").asString();
            expiresAt = clock.instant().plusSeconds(Math.max(auth.path("lease_duration").asLong(0), 0));
            return cached;
        } catch (IOException | JacksonException error) {
            throw new IllegalStateException("OpenBao indisponível em " + address + ".", error);
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Login no OpenBao interrompido.", error);
        }
    }

    private static String[] credentials(String roleId, String secretId, Path file) {
        if (!roleId.isBlank() && !secretId.isBlank()) return new String[] {roleId.trim(), secretId.trim()};
        if (file == null || !Files.isRegularFile(file)) return null;
        try {
            JsonNode node = JSON.readTree(Files.readString(file));
            return new String[] {node.required("role_id").asString().trim(), node.required("secret_id").asString().trim()};
        } catch (IOException | JacksonException error) {
            throw new IllegalStateException("Arquivo de credencial do OpenBao ilegível: " + file + ".", error);
        }
    }

    private static boolean isLocal(String host) {
        return "127.0.0.1".equals(host) || "localhost".equals(host) || "openbao".equals(host);
    }
}
