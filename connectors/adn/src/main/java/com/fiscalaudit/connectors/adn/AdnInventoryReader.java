package com.fiscalaudit.connectors.adn;

import com.fiscalaudit.fiscaldocuments.domain.InvalidFiscalXmlException;
import com.fiscalaudit.fiscaldocuments.domain.NfseDocument;
import com.fiscalaudit.fiscaldocuments.domain.NfseScope;
import com.fiscalaudit.fiscaldocuments.xml.NfseNacionalParser;
import com.fiscalaudit.shared.Cnpj;
import java.time.Duration;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Lê a fila de distribuição do ADN de uma empresa, do NSU inicial até o fim, e separa as NFS-e emitidas
 * por ela no mês informado. Com uma {@link Base}, continua de onde a leitura anterior parou (ADR-016).
 *
 * <p>A fila é lida inteira porque a data de geração do NSU não coincide com a data de emissão (notas
 * enviadas com atraso) e {@code /DFe/PrimeiroNSU} não aceita {@code cnpjConsulta}. O XML só fica em memória
 * durante a leitura dos campos; o resultado guarda os campos e o SHA-256.
 */
public final class AdnInventoryReader {

    /** Pausa entre chamadas. O ADN não publica limite de taxa; o valor é conservador. */
    public interface Pacer {
        void pause(Duration duration) throws InterruptedException;
    }

    /**
     * Tentativas por página em falha transitória (conexão encerrada sem resposta, timeout, HTTP 429/5xx).
     * Observado em 10/12/2026: o ADN fechou uma conexão sem resposta, e a mesma consulta funcionou minutos depois.
     */
    static final int MAX_TENTATIVAS = 4;
    private static final long ESPERA_BASE_MS = 2_000;

    private final DistributionSource client;
    private final NfseNacionalParser parser;
    private final Pacer pacer;
    private final Duration interval;
    private final int maxPages;

    public AdnInventoryReader(DistributionSource client, NfseNacionalParser parser, Pacer pacer,
            Duration interval, int maxPages) {
        this.client = Objects.requireNonNull(client, "client");
        this.parser = Objects.requireNonNull(parser, "parser");
        this.pacer = Objects.requireNonNull(pacer, "pacer");
        this.interval = Objects.requireNonNull(interval, "interval");
        if (maxPages <= 0) {
            throw new IllegalArgumentException("maxPages deve ser positivo.");
        }
        this.maxPages = maxPages;
    }

    /**
     * Documentos de leituras anteriores, guardados pela aplicação, e o NSU até onde a fila já foi lida.
     *
     * @param ultimoNsu          a leitura continua a partir daqui (exclusive)
     * @param documentos         NFS-e e cancelamentos guardados que podem ser do período (com o XML original)
     * @param pendentesDeLeitura NSUs guardados cujo XML não pôde ser lido antes: são lidos de novo a cada execução
     */
    public record Base(long ultimoNsu, List<DistributedDocument> documentos, Set<Long> pendentesDeLeitura) {
        public static final Base VAZIA = new Base(0, List.of(), Set.of());

        public Base {
            if (ultimoNsu < 0) {
                throw new IllegalArgumentException("NSU negativo.");
            }
            documentos = List.copyOf(documentos);
            pendentesDeLeitura = Set.copyOf(pendentesDeLeitura);
        }
    }

    /**
     * Recebe o que a leitura trouxe de novo, para ser guardado: cada NFS-e (lida ou não) e cada cancelamento, e o fim
     * de cada página. Só depois de {@link #pagina(long)} os documentos daquela página podem avançar o cursor.
     * Também recebe as NFS-e da base que antes não puderam ser lidas e agora puderam.
     */
    public interface Destino {
        Destino NENHUM = new Destino() {
            @Override
            public void documento(DistributedDocument doc, NfseDocument nota, String erro) {
            }

            @Override
            public void pagina(long ultimoNsu) {
            }
        };

        void documento(DistributedDocument doc, NfseDocument nota, String erro);

        void pagina(long ultimoNsu);
    }

    public AdnInventory read(Cnpj empresa, YearMonth mes, ZoneId zona, long nsuInicial) {
        return read(empresa, mes, zona, nsuInicial, NfseScope.EMITIDAS_POR_EMISSAO);
    }

    /** Lê a fila inteira a partir do NSU e separa as NFS-e do escopo (emitidas ou recebidas; competência ou emissão). */
    public AdnInventory read(Cnpj empresa, YearMonth mes, ZoneId zona, long nsuInicial, NfseScope escopo) {
        return read(empresa, mes, zona, escopo, new Base(nsuInicial, List.of(), Set.of()), Destino.NENHUM);
    }

    /**
     * Junta a base guardada com o que chegou na fila depois de {@code base.ultimoNsu()} e separa as NFS-e do escopo.
     * Os documentos novos vão para o {@code destino} página a página.
     */
    public AdnInventory read(Cnpj empresa, YearMonth mes, ZoneId zona, NfseScope escopo, Base base, Destino destino) {
        Objects.requireNonNull(base, "base");
        Objects.requireNonNull(destino, "destino");
        Map<String, NfseDocument> notas = new LinkedHashMap<>();
        Set<String> canceladas = new HashSet<>();
        List<String> naoInterpretados = new ArrayList<>();
        List<DistributedDocument> guardados = new ArrayList<>(base.documentos());
        guardados.sort(Comparator.comparingLong(DistributedDocument::nsu));
        for (DistributedDocument doc : guardados) {
            process(doc, empresa, mes, zona, escopo, notas, canceladas, naoInterpretados,
                    base.pendentesDeLeitura().contains(doc.nsu()), false, destino);
        }
        long nsu = base.ultimoNsu();
        int paginas = 0;
        int lidos = 0;
        String tipoConsulta = null;
        String motivo = null;
        boolean fim = false;

        while (!fim) {
            if (paginas >= maxPages) {
                motivo = "limite de " + maxPages + " páginas atingido no NSU " + nsu + " antes do fim da fila";
                break;
            }
            if (paginas > 0) {
                try {
                    pacer.pause(interval);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    motivo = "leitura interrompida no NSU " + nsu;
                    break;
                }
            }
            DistributionPage page = null;
            for (int tentativa = 1; page == null && motivo == null; tentativa++) {
                try {
                    page = client.fetch(nsu, empresa, true);
                } catch (AdnUnavailableException e) {
                    if (!e.transitoria() || tentativa >= MAX_TENTATIVAS) {
                        motivo = e.getMessage() + " (NSU " + nsu
                                + (e.transitoria() ? ", após " + tentativa + " tentativas" : "") + ")";
                        break;
                    }
                    try {
                        pacer.pause(espera(tentativa));
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                        motivo = "leitura interrompida no NSU " + nsu;
                    }
                }
            }
            if (page == null) {
                break;
            }
            paginas++;
            if (page.tipoConsulta() != null) {
                tipoConsulta = page.tipoConsulta();
            }
            if (DistributionPage.NENHUM_DOCUMENTO_LOCALIZADO.equals(page.statusProcessamento())) {
                fim = true;
                continue;
            }
            if (!DistributionPage.DOCUMENTOS_LOCALIZADOS.equals(page.statusProcessamento())
                    || page.documentos().isEmpty()) {
                motivo = "ADN respondeu HTTP " + page.httpStatus() + " " + page.statusProcessamento() + " no NSU "
                        + nsu + (page.erros().isEmpty() ? " sem código de erro" : ": " + String.join("; ", page.erros()));
                break;
            }
            long maior = nsu;
            for (DistributedDocument doc : page.documentos()) {
                maior = Math.max(maior, doc.nsu());
            }
            if (maior <= nsu) {
                motivo = "o NSU não avançou depois do NSU " + nsu;
                break;
            }
            for (DistributedDocument doc : page.documentos()) {
                lidos++;
                process(doc, empresa, mes, zona, escopo, notas, canceladas, naoInterpretados, false, true, destino);
            }
            destino.pagina(maior);
            nsu = maior;
        }
        if (motivo == null && !naoInterpretados.isEmpty()) {
            // Uma NFS-e ilegível pode ser do escopo: sem lê-la, a ausência dela no SIEG não pode ser descartada.
            motivo = naoInterpretados.size() + " NFS-e da fila do ADN não puderam ser lidas (" + naoInterpretados.get(0)
                    + ")";
        }
        return new AdnInventory(motivo == null, motivo, List.copyOf(notas.values()), canceladas, paginas, lidos,
                nsu, naoInterpretados, tipoConsulta, base.ultimoNsu(), guardados.size());
    }

    /** Backoff exponencial (2 s, 4 s, 8 s) com jitter de até 50% para não sincronizar retentativas. */
    static Duration espera(int tentativa) {
        long base = ESPERA_BASE_MS << (tentativa - 1);
        return Duration.ofMillis(base + ThreadLocalRandom.current().nextLong(base / 2 + 1));
    }

    /**
     * Classifica um documento da fila (novo ou da base). Documentos novos vão sempre para o destino; os da base só
     * quando estavam pendentes de leitura e agora puderam ser lidos.
     */
    private void process(DistributedDocument doc, Cnpj empresa, YearMonth mes, ZoneId zona, NfseScope escopo,
            Map<String, NfseDocument> notas, Set<String> canceladas, List<String> naoInterpretados, boolean pendente,
            boolean novo, Destino destino) {
        if (doc.isCancelamento()) {
            if (doc.chaveAcesso() != null) {
                canceladas.add(doc.chaveAcesso());
                if (novo) {
                    destino.documento(doc, null, null);
                }
            }
            return;
        }
        if (!doc.isNfse()) {
            return;
        }
        if (doc.xml() == null) {
            naoInterpretados.add("NSU " + doc.nsu() + ": sem XML");
            if (novo) {
                destino.documento(doc, null, "sem XML");
            }
            return;
        }
        NfseDocument nota;
        try {
            nota = parser.parse(doc.xml());
        } catch (InvalidFiscalXmlException e) {
            naoInterpretados.add("NSU " + doc.nsu() + ": " + e.getMessage());
            if (novo) {
                destino.documento(doc, null, e.getMessage());
            }
            return;
        }
        if (novo || pendente) {
            destino.documento(doc, nota, null);
        }
        if (escopo.pertence(nota, empresa.value(), mes, zona)) {
            notas.putIfAbsent(nota.chaveAcesso(), nota);
        }
    }
}
