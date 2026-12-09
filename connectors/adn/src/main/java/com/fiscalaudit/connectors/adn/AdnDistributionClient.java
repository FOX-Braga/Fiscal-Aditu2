package com.fiscalaudit.connectors.adn;

import com.fiscalaudit.fiscaldocuments.xml.CompressedPayloads;
import com.fiscalaudit.shared.Cnpj;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Cliente somente leitura de {@code GET /DFe/{NSU}} do ADN Contribuinte.
 *
 * <p>Contrato: especificação OpenAPI oficial "API NFS-e - ADN Contribuinte" v1 (docs/integrations, seção 2).
 * A autenticação é mTLS, configurada no {@link HttpClient} recebido. {@code cnpjConsulta} é sempre enviado:
 * sem ele o ADN responde {@code REJEICAO} sem código de erro (observado em 09/12/2026).
 */
public final class AdnDistributionClient implements DistributionSource {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final URI baseUri;
    private final HttpClient http;
    private final Duration timeout;
    private final CompressedPayloads payloads;

    public AdnDistributionClient(URI baseUri, HttpClient http, Duration timeout, CompressedPayloads payloads) {
        String base = Objects.requireNonNull(baseUri, "baseUri").toString();
        if (!base.startsWith("https://")) {
            throw new IllegalArgumentException("O ADN exige HTTPS.");
        }
        this.baseUri = URI.create(base.endsWith("/") ? base : base + "/");
        this.http = Objects.requireNonNull(http, "http");
        this.timeout = Objects.requireNonNull(timeout, "timeout");
        this.payloads = Objects.requireNonNull(payloads, "payloads");
    }

    /** Documentos a partir do NSU informado (exclusive) para o CNPJ consultado. */
    @Override
    public DistributionPage fetch(long nsu, Cnpj cnpjConsulta, boolean lote) {
        if (nsu < 0) {
            throw new IllegalArgumentException("NSU negativo.");
        }
        URI uri = baseUri.resolve("DFe/" + nsu + "?cnpjConsulta=" + cnpjConsulta.value() + "&lote=" + lote);
        HttpRequest request = HttpRequest.newBuilder(uri)
                .timeout(timeout)
                .header("Accept", "application/json")
                .GET()
                .build();
        HttpResponse<String> response;
        try {
            response = http.send(request, HttpResponse.BodyHandlers.ofString());
        } catch (IOException e) {
            throw new AdnUnavailableException("Falha de comunicação com o ADN: " + e.getClass().getSimpleName()
                    + (e.getMessage() == null ? "" : " - " + e.getMessage()), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AdnUnavailableException("Consulta ao ADN interrompida.", e);
        }
        int status = response.statusCode();
        if (status != 200 && status != 400 && status != 404) {
            throw new AdnUnavailableException("O ADN respondeu HTTP " + status + ".");
        }
        return parse(status, response.body());
    }

    DistributionPage parse(int status, String body) {
        JsonNode root;
        try {
            root = JSON.readTree(body);
        } catch (JacksonException e) {
            throw new AdnUnavailableException("O ADN respondeu HTTP " + status + " com corpo que não é JSON.", e);
        }
        if (root == null || !root.isObject()) {
            throw new AdnUnavailableException("O ADN respondeu HTTP " + status + " sem objeto JSON.");
        }
        List<DistributedDocument> docs = new ArrayList<>();
        for (JsonNode item : root.path("LoteDFe")) {
            String arquivo = text(item, "ArquivoXml");
            byte[] xml = arquivo == null ? null : payloads.gunzip(CompressedPayloads.base64(arquivo));
            docs.add(new DistributedDocument(item.path("NSU").asLong(-1), text(item, "ChaveAcesso"),
                    text(item, "TipoDocumento"), text(item, "TipoEvento"), text(item, "DataHoraGeracao"), xml));
        }
        List<String> erros = new ArrayList<>();
        for (JsonNode erro : root.path("Erros")) {
            erros.add(text(erro, "Codigo") + ": " + text(erro, "Descricao")
                    + (text(erro, "Complemento") == null ? "" : " (" + text(erro, "Complemento") + ")"));
        }
        return new DistributionPage(status, text(root, "StatusProcessamento"), text(root, "TipoConsulta"),
                text(root, "TipoAmbiente"), docs, erros);
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || value.isNull()) {
            return null;
        }
        String text = value.asString();
        return text.isBlank() ? null : text;
    }
}
