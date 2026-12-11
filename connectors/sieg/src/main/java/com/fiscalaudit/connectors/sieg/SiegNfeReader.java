package com.fiscalaudit.connectors.sieg;

import com.fiscalaudit.fiscaldocuments.domain.InvalidFiscalXmlException;
import com.fiscalaudit.fiscaldocuments.domain.NfeDocument;
import com.fiscalaudit.fiscaldocuments.domain.NfeEvento;
import com.fiscalaudit.fiscaldocuments.xml.NfeParser;
import com.fiscalaudit.shared.Cnpj;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Lê do SIEG as NF-e modelo 55 da empresa no mês (emitidas por {@code CnpjEmit} ou recebidas por {@code CnpjDest}):
 * conta com {@code contar-xmls}, pagina {@code baixar-xmls} de 50 em 50 e busca os eventos de cancelamento
 * (110111 e 110112) em {@code baixar-eventos}. Somente leitura.
 *
 * <p>O inventário só é completo quando a quantidade de XMLs recebidos bate com a contagem e todos foram lidos.
 * A mesma chave repetida conta uma vez e fica registrada em {@code duplicadas}.
 */
public final class SiegNfeReader {

    /** Cancelamentos chegam depois da emissão: a janela de eventos vai até 31 dias após o fim do mês. */
    static final int DIAS_APOS_O_MES_PARA_EVENTOS = 31;
    private static final List<Integer> TIPOS_DE_CANCELAMENTO = List.of(110111, 110112);

    private final SiegClient client;
    private final NfeParser parser;

    public SiegNfeReader(SiegClient client, NfeParser parser) {
        this.client = Objects.requireNonNull(client, "client");
        this.parser = Objects.requireNonNull(parser, "parser");
    }

    /**
     * @param hoje limite da janela de eventos; o mês de cada nota é o da data de emissão no fuso informado no próprio
     *             {@code dhEmi} (horário local do emitente), como a data de emissão impressa na nota
     */
    public SiegNfeInventory read(Cnpj empresa, YearMonth mes, boolean recebidas, LocalDate hoje) {
        LocalDate inicio = mes.atDay(1);
        LocalDate fim = mes.atEndOfMonth();
        int contagem;
        try {
            contagem = client.contarNfe(empresa, inicio, fim, recebidas);
        } catch (SiegException e) {
            return new SiegNfeInventory(false, "contagem indisponível: " + e.getMessage(), -1, 0, 0, List.of(),
                    false, "não consultados", 0, List.of(), List.of(), List.of(), List.of());
        }
        Map<String, NfeDocument> notas = new LinkedHashMap<>();
        List<String> fora = new ArrayList<>();
        List<String> naoLidos = new ArrayList<>();
        List<String> duplicadas = new ArrayList<>();
        int maxPaginas = contagem / SiegClient.TAKE_MAXIMO + 2;
        int recebidos = 0;
        int paginas = 0;
        String motivo = null;
        for (int skip = 0; ; skip += SiegClient.TAKE_MAXIMO) {
            if (paginas >= maxPaginas) {
                motivo = "o SIEG continuou entregando XMLs além da contagem informada (" + contagem + ")";
                break;
            }
            List<byte[]> xmls;
            try {
                xmls = client.baixarNfe(empresa, inicio, fim, SiegClient.TAKE_MAXIMO, skip, recebidas);
            } catch (SiegException e) {
                motivo = "falha na página com Skip " + skip + ": " + e.getMessage();
                break;
            }
            paginas++;
            recebidos += xmls.size();
            for (byte[] xml : xmls) {
                classify(xml, empresa, mes, recebidas, notas, fora, naoLidos, duplicadas);
            }
            if (xmls.size() < SiegClient.TAKE_MAXIMO) {
                break;
            }
        }
        if (motivo == null && recebidos != contagem) {
            motivo = "o SIEG contou " + contagem + " NF-e e entregou " + recebidos + " XMLs";
        }
        if (motivo == null && !naoLidos.isEmpty()) {
            motivo = naoLidos.size() + " XML(s) do SIEG não puderam ser lidos como NF-e";
        }

        LocalDate fimEventos = fim.plusDays(DIAS_APOS_O_MES_PARA_EVENTOS);
        if (fimEventos.isAfter(hoje)) fimEventos = hoje.isBefore(inicio) ? inicio : hoje;
        List<NfeEvento> eventos = new ArrayList<>();
        int eventosRecebidos = 0;
        String motivoEventos = null;
        outer:
        for (int tipo : TIPOS_DE_CANCELAMENTO) {
            for (int skip = 0, pagina = 0; ; skip += SiegClient.TAKE_MAXIMO, pagina++) {
                if (pagina >= 200) {
                    motivoEventos = "eventos " + tipo + ": mais de 200 páginas; leitura interrompida";
                    break outer;
                }
                List<byte[]> xmls;
                try {
                    xmls = client.baixarEventosNfe(empresa, tipo, inicio, fimEventos, SiegClient.TAKE_MAXIMO, skip, recebidas);
                } catch (SiegException e) {
                    motivoEventos = "eventos " + tipo + ", Skip " + skip + ": " + e.getMessage();
                    break outer;
                }
                eventosRecebidos += xmls.size();
                for (byte[] xml : xmls) {
                    try {
                        NfeEvento evento = parser.evento(xml);
                        if (notas.containsKey(evento.chave().valor())) eventos.add(evento);
                    } catch (InvalidFiscalXmlException e) {
                        motivoEventos = "evento ilegível: " + e.getMessage();
                    }
                }
                if (xmls.size() < SiegClient.TAKE_MAXIMO) {
                    break;
                }
            }
        }
        return new SiegNfeInventory(motivo == null, motivo, contagem, recebidos, paginas, List.copyOf(notas.values()),
                motivoEventos == null, motivoEventos, eventosRecebidos, eventos, fora, naoLidos, duplicadas);
    }

    private void classify(byte[] xml, Cnpj empresa, YearMonth mes, boolean recebidas,
            Map<String, NfeDocument> notas, List<String> fora, List<String> naoLidos, List<String> duplicadas) {
        NfeDocument nota;
        try {
            nota = parser.nota(xml);
        } catch (InvalidFiscalXmlException e) {
            naoLidos.add(e.getMessage());
            return;
        }
        String chave = nota.chave().valor();
        boolean doPapel = recebidas ? empresa.value().equals(nota.destinatario()) : empresa.value().equals(nota.emitente());
        if (!doPapel) {
            fora.add(chave + ": empresa não é a " + (recebidas ? "destinatária" : "emitente"));
        } else if (!YearMonth.from(nota.dataEmissao()).equals(mes)) {
            fora.add(chave + ": emissão fora do mês");
        } else if (notas.putIfAbsent(chave, nota) != null) {
            duplicadas.add(chave);
        }
    }
}
