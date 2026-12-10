package com.fiscalaudit.connectors.sieg;

import com.fiscalaudit.fiscaldocuments.domain.InvalidFiscalXmlException;
import com.fiscalaudit.fiscaldocuments.domain.MunicipalNfse;
import com.fiscalaudit.fiscaldocuments.domain.NfseDocument;
import com.fiscalaudit.fiscaldocuments.domain.NfseScope;
import com.fiscalaudit.fiscaldocuments.xml.AbrasfNfseParser;
import com.fiscalaudit.fiscaldocuments.xml.NfseNacionalParser;
import com.fiscalaudit.shared.Cnpj;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Lê do SIEG as NFS-e emitidas pela empresa no mês: conta com {@code contar-xmls} e pagina
 * {@code baixar-xmls} de 50 em 50. O inventário só é completo quando a quantidade recebida bate com a
 * contagem e todos os XMLs puderam ser lidos. Chaves repetidas são mantidas para o motor apontá-las.
 */
public final class SiegInventoryReader {

    private final SiegClient client;
    private final NfseNacionalParser parser;
    private final AbrasfNfseParser abrasf = new AbrasfNfseParser();

    public SiegInventoryReader(SiegClient client, NfseNacionalParser parser) {
        this.client = Objects.requireNonNull(client, "client");
        this.parser = Objects.requireNonNull(parser, "parser");
    }

    public SiegInventory read(Cnpj empresa, YearMonth mes, ZoneId zona) {
        return read(empresa, mes, zona, NfseScope.EMITIDAS_POR_EMISSAO, LocalDate.now(zona));
    }

    /**
     * Lê as NFS-e da empresa no escopo. O SIEG só filtra por data de emissão: por competência a janela pedida vai até
     * o fim do mês seguinte e as notas de outra competência ficam em {@code foraDoEscopo}.
     */
    public SiegInventory read(Cnpj empresa, YearMonth mes, ZoneId zona, NfseScope escopo, LocalDate hoje) {
        LocalDate[] janela = escopo.janelaDeEmissao(mes, hoje);
        LocalDate inicio = janela[0];
        LocalDate fim = janela[1];
        boolean recebidas = escopo.papel() == NfseScope.Papel.RECEBIDAS;
        List<NfseDocument> notas = new ArrayList<>();
        List<String> fora = new ArrayList<>();
        List<String> naoLidos = new ArrayList<>();
        List<MunicipalNfse> municipais = new ArrayList<>();
        int contagem;
        try {
            contagem = client.contarNfse(empresa, inicio, fim, recebidas);
        } catch (SiegException e) {
            return new SiegInventory(false, "contagem indisponível: " + e.getMessage(), List.of(), -1, 0, 0,
                    List.of(), List.of());
        }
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
                xmls = client.baixarNfse(empresa, inicio, fim, SiegClient.TAKE_MAXIMO, skip, recebidas);
            } catch (SiegException e) {
                motivo = "falha na página com Skip " + skip + ": " + e.getMessage();
                break;
            }
            paginas++;
            recebidos += xmls.size();
            for (byte[] xml : xmls) {
                classify(xml, empresa, mes, zona, escopo, notas, municipais, fora, naoLidos);
            }
            if (xmls.size() < SiegClient.TAKE_MAXIMO) {
                break;
            }
        }
        if (motivo == null && recebidos != contagem) {
            motivo = "o SIEG contou " + contagem + " NFS-e e entregou " + recebidos + " XMLs";
        }
        if (motivo == null && !naoLidos.isEmpty()) {
            motivo = naoLidos.size() + " XML(s) do SIEG não puderam ser comparados pela chave";
        }
        return new SiegInventory(motivo == null, motivo, notas, contagem, recebidos, paginas,
                fora, naoLidos, municipais);
    }

    private static String papel(NfseScope escopo) {
        return escopo.papel() == NfseScope.Papel.EMITIDAS ? "prestadora" : "tomadora";
    }

    private void classify(byte[] xml, Cnpj empresa, YearMonth mes, ZoneId zona, NfseScope escopo, List<NfseDocument> notas,
            List<MunicipalNfse> municipais, List<String> fora, List<String> naoLidos) {
        NfseDocument nota;
        try {
            nota = parser.parse(xml);
        } catch (InvalidFiscalXmlException e) {
            if (!abrasf.isAbrasf(xml)) {
                naoLidos.add(e.getMessage());
                return;
            }
            try {
                for (MunicipalNfse m : abrasf.parse(xml)) {
                    if (!escopo.doPapel(empresa.value(), m.prestador(), m.tomador())) {
                        fora.add("municipal " + m.numero() + ": empresa não é a " + papel(escopo));
                    } else if (!escopo.noMes(mes, m.competencia(), m.dataEmissao())) {
                        fora.add("municipal " + m.numero() + ": fora do mês (" + escopo.descricao() + ")");
                    } else {
                        municipais.add(m);
                    }
                }
            } catch (InvalidFiscalXmlException municipal) {
                naoLidos.add("XML municipal ilegível: " + municipal.getMessage());
            }
            return;
        }
        if (!escopo.doPapel(empresa.value(), nota.prestador(), nota.tomador())) {
            fora.add(nota.chaveAcesso() + ": empresa não é a " + papel(escopo));
        } else if (!escopo.noMes(mes, nota.competencia(), nota.dataEmissao().atZoneSameInstant(zona).toLocalDate())) {
            fora.add(nota.chaveAcesso() + ": fora do mês (" + escopo.descricao() + ")");
        } else {
            notas.add(nota);
        }
    }
}
