package com.fiscalaudit.connectors.adn;

import com.fiscalaudit.fiscaldocuments.domain.InvalidFiscalXmlException;
import com.fiscalaudit.fiscaldocuments.domain.NfseDocument;
import com.fiscalaudit.fiscaldocuments.xml.NfseNacionalParser;
import com.fiscalaudit.shared.Cnpj;
import java.time.Duration;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Lê a fila de distribuição do ADN de uma empresa, do NSU inicial até o fim, e separa as NFS-e emitidas
 * por ela no mês informado.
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

    public AdnInventory read(Cnpj empresa, YearMonth mes, ZoneId zona, long nsuInicial) {
        Map<String, NfseDocument> notas = new LinkedHashMap<>();
        Set<String> canceladas = new HashSet<>();
        List<String> naoInterpretados = new ArrayList<>();
        long nsu = nsuInicial;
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
            DistributionPage page;
            try {
                page = client.fetch(nsu, empresa, true);
            } catch (AdnUnavailableException e) {
                motivo = e.getMessage() + " (NSU " + nsu + ")";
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
                lidos++;
                maior = Math.max(maior, doc.nsu());
                if (doc.isCancelamento() && doc.chaveAcesso() != null) {
                    canceladas.add(doc.chaveAcesso());
                } else if (doc.isNfse()) {
                    collect(doc, empresa, mes, zona, notas, naoInterpretados);
                }
            }
            if (maior <= nsu) {
                motivo = "o NSU não avançou depois do NSU " + nsu;
                break;
            }
            nsu = maior;
        }
        return new AdnInventory(motivo == null, motivo, List.copyOf(notas.values()), canceladas, paginas, lidos,
                nsu, naoInterpretados, tipoConsulta);
    }

    private void collect(DistributedDocument doc, Cnpj empresa, YearMonth mes, ZoneId zona,
            Map<String, NfseDocument> notas, List<String> naoInterpretados) {
        if (doc.xml() == null) {
            naoInterpretados.add("NSU " + doc.nsu() + ": sem XML");
            return;
        }
        NfseDocument nota;
        try {
            nota = parser.parse(doc.xml());
        } catch (InvalidFiscalXmlException e) {
            naoInterpretados.add("NSU " + doc.nsu() + ": " + e.getMessage());
            return;
        }
        if (empresa.value().equals(nota.prestador())
                && YearMonth.from(nota.dataEmissao().atZoneSameInstant(zona)).equals(mes)) {
            notas.putIfAbsent(nota.chaveAcesso(), nota);
        }
    }
}
