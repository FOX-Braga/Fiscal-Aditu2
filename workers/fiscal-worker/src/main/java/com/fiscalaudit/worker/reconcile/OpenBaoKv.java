package com.fiscalaudit.worker.reconcile;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Objects;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Leitura de um campo de segredo KV versão 2 no OpenBao. O valor nunca é registrado em log. */
final class OpenBaoKv {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final URI address;
    private final HttpClient http;

    OpenBaoKv(URI address, HttpClient http) {
        this.address = Objects.requireNonNull(address, "address");
        this.http = Objects.requireNonNull(http, "http");
    }

    /**
     * @param reference {@code montagem/caminho}, por exemplo {@code kv/SIEG}
     */
    String read(String token, String reference, String field) {
        JsonNode value = readData(token, reference).get(field);
        if (value == null || !value.isString() || value.asString().isBlank()) {
            throw new IllegalStateException("Campo de segredo obrigatório ausente em " + reference + ".");
        }
        return value.asString().trim();
    }

    JsonNode readData(String token, String reference) {
        int slash = reference.indexOf('/');
        if (slash <= 0 || slash == reference.length() - 1) {
            throw new IllegalArgumentException("Referência de segredo deve ter o formato montagem/caminho.");
        }
        URI uri = address.resolve("/v1/" + reference.substring(0, slash) + "/data/" + reference.substring(slash + 1));
        HttpRequest request = HttpRequest.newBuilder(uri)
                .timeout(Duration.ofSeconds(10))
                .header("X-Vault-Token", token)
                .GET()
                .build();
        HttpResponse<String> response;
        try {
            response = http.send(request, HttpResponse.BodyHandlers.ofString());
        } catch (IOException e) {
            throw new IllegalStateException("OpenBao indisponível em " + address + ".", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Leitura do OpenBao interrompida.", e);
        }
        if (response.statusCode() != 200) {
            throw new IllegalStateException("O OpenBao não liberou a leitura de " + reference + " (HTTP "
                    + response.statusCode() + ").");
        }
        try {
            return JSON.readTree(response.body()).required("data").required("data");
        } catch (JacksonException e) {
            throw new IllegalStateException("Resposta do OpenBao ilegível.", e);
        }
    }
}
