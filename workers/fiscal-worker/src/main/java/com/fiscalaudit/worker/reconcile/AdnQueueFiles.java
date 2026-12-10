package com.fiscalaudit.worker.reconcile;

import com.fiscalaudit.connectors.adn.AdnInventoryReader;
import com.fiscalaudit.connectors.adn.DistributedDocument;
import com.fiscalaudit.fiscaldocuments.domain.NfseDocument;
import com.fiscalaudit.fiscaldocuments.xml.CompressedPayloads;
import com.fiscalaudit.fiscaldocuments.xml.NfseNacionalParser;
import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.GZIPOutputStream;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Arquivos JSON Lines trocados com a API para a leitura incremental da fila do ADN (ADR-016).
 *
 * <p>{@code adn-base.jsonl} (escrito pela API, lido aqui): uma linha {@code {"tipo":"cursor","ultimoNsu":N}} e uma
 * linha {@code {"tipo":"documento",...}} por documento guardado, com o XML original em GZip + Base64.
 *
 * <p>{@code adn-novos.jsonl} (escrito aqui, lido pela API): uma linha {@code {"tipo":"documento",...}} por documento
 * novo e uma linha {@code {"tipo":"pagina","ultimoNsu":N}} ao fim de cada página. A API só aceita os documentos
 * até a última linha de página: o que vier depois (processo interrompido) é descartado e lido de novo.
 */
final class AdnQueueFiles {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private AdnQueueFiles() {
    }

    /** Lê a base exportada pela API; arquivo ausente equivale a ler a fila inteira. */
    static AdnInventoryReader.Base readBase(Path file, CompressedPayloads payloads) {
        if (file == null || !Files.isRegularFile(file)) {
            return AdnInventoryReader.Base.VAZIA;
        }
        long ultimoNsu = -1;
        List<DistributedDocument> docs = new ArrayList<>();
        Set<Long> pendentes = new HashSet<>();
        try (BufferedReader in = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            for (String line = in.readLine(); line != null; line = in.readLine()) {
                if (line.isBlank()) {
                    continue;
                }
                JsonNode node = JSON.readTree(line);
                switch (node.path("tipo").asString("")) {
                    case "cursor" -> ultimoNsu = node.path("ultimoNsu").asLong(-1);
                    case "documento" -> {
                        String xml = text(node, "xmlGzip");
                        DistributedDocument doc = new DistributedDocument(node.path("nsu").asLong(-1), text(node, "chave"),
                                text(node, "tipoDocumento"), text(node, "tipoEvento"), text(node, "dataHoraGeracao"),
                                xml == null ? null : payloads.gunzip(Base64.getDecoder().decode(xml)));
                        if (doc.nsu() <= 0) {
                            throw new IllegalStateException("Base do ADN com NSU inválido.");
                        }
                        docs.add(doc);
                        if (node.path("pendente").asBoolean(false)) {
                            pendentes.add(doc.nsu());
                        }
                    }
                    default -> throw new IllegalStateException("Linha desconhecida na base do ADN.");
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Não foi possível ler a base do ADN.", e);
        }
        if (ultimoNsu < 0) {
            throw new IllegalStateException("Base do ADN sem a linha do cursor.");
        }
        return new AdnInventoryReader.Base(ultimoNsu, docs, pendentes);
    }

    /** Grava os documentos novos e as marcas de página, com flush a cada página. */
    static final class Novos implements AdnInventoryReader.Destino, Closeable {
        private final BufferedWriter out;

        Novos(Path file) {
            try {
                this.out = Files.newBufferedWriter(file, StandardCharsets.UTF_8);
            } catch (IOException e) {
                throw new UncheckedIOException("Não foi possível criar o arquivo de documentos novos do ADN.", e);
            }
        }

        @Override
        public void documento(DistributedDocument doc, NfseDocument nota, String erro) {
            Map<String, Object> line = new LinkedHashMap<>();
            line.put("tipo", "documento");
            line.put("nsu", doc.nsu());
            line.put("categoria", doc.isCancelamento() ? "CANCELAMENTO" : "NFSE");
            line.put("chave", nota != null ? nota.chaveAcesso() : doc.chaveAcesso());
            line.put("tipoDocumento", doc.tipoDocumento());
            line.put("tipoEvento", doc.tipoEvento());
            line.put("dataHoraGeracao", doc.dataHoraGeracao());
            line.put("legivel", nota != null);
            line.put("erro", erro);
            if (nota != null) {
                line.put("prestador", nota.prestador());
                line.put("tomador", nota.tomador());
                line.put("competencia", nota.competencia() == null ? null : nota.competencia().toString());
                line.put("emissao", nota.dataEmissao().toString());
            }
            if (doc.xml() != null) {
                line.put("sha256", NfseNacionalParser.sha256(doc.xml()));
                line.put("xmlGzip", Base64.getEncoder().encodeToString(gzip(doc.xml())));
            }
            write(line);
        }

        @Override
        public void pagina(long ultimoNsu) {
            write(Map.of("tipo", "pagina", "ultimoNsu", ultimoNsu));
            try {
                out.flush();
            } catch (IOException e) {
                throw new UncheckedIOException("Não foi possível gravar os documentos novos do ADN.", e);
            }
        }

        private void write(Map<String, Object> line) {
            try {
                out.write(JSON.writeValueAsString(line));
                out.newLine();
            } catch (IOException e) {
                throw new UncheckedIOException("Não foi possível gravar os documentos novos do ADN.", e);
            }
        }

        @Override
        public void close() {
            try {
                out.close();
            } catch (IOException e) {
                throw new UncheckedIOException("Não foi possível fechar o arquivo de documentos novos do ADN.", e);
            }
        }
    }

    static byte[] gzip(byte[] data) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream(data.length / 3 + 64);
        try (GZIPOutputStream zip = new GZIPOutputStream(bytes)) {
            zip.write(data);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return bytes.toByteArray();
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value == null || value.isNull() ? null : value.asString();
    }
}
