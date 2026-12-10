package com.fiscalaudit.worker.reconcile;

import com.fiscalaudit.connectors.adn.AdnInventory;
import com.fiscalaudit.connectors.sieg.SiegInventory;
import com.fiscalaudit.fiscaldocuments.domain.InvalidFiscalXmlException;
import com.fiscalaudit.fiscaldocuments.domain.MunicipalNfse;
import com.fiscalaudit.fiscaldocuments.domain.NfseDocument;
import com.fiscalaudit.fiscaldocuments.xml.NfseNacionalParser;
import com.fiscalaudit.reconciliation.domain.Discrepancy;
import com.fiscalaudit.reconciliation.domain.InventoryItem;
import com.fiscalaudit.reconciliation.domain.ReconciliationEngine;
import com.fiscalaudit.reconciliation.domain.ReconciliationResult;
import com.fiscalaudit.reconciliation.domain.SourceInventory;
import com.fiscalaudit.shared.Cnpj;
import java.math.BigDecimal;
import java.text.NumberFormat;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Conciliação mensal das NFS-e emitidas por uma empresa: ADN (referência) × SIEG (destino).
 *
 * <p>Somente leitura e somente aviso: nenhuma nota é buscada, enviada ou excluída. Para cada nota ausente no
 * SIEG, faz uma consulta por chave para separar ausência real de diferença no filtro de data do SIEG.
 */
final class MonthlyReconciliation {

    static final String ADN = "ADN";
    static final String SIEG = "SIEG";
    private static final Locale PT_BR = Locale.forLanguageTag("pt-BR");
    private static final DateTimeFormatter DATA = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    interface AdnSource {
        AdnInventory read(Cnpj empresa, YearMonth mes, ZoneId zona);
    }

    interface SiegSource {
        SiegInventory read(Cnpj empresa, YearMonth mes, ZoneId zona);

        List<byte[]> byKey(String chave);
    }

    record Confirmation(String chaveAcesso, String resultado) {
    }

    record Outcome(
            AdnInventory adn,
            SiegInventory sieg,
            ReconciliationResult resultado,
            List<Confirmation> confirmacoes,
            List<String> avisos,
            Map<String, MunicipalNfse> espelhos,
            List<MunicipalNfse> municipaisSemPar) {
    }

    private final AdnSource adn;
    private final SiegSource sieg;
    private final NfseNacionalParser parser;
    private final int maxConfirmations;
    /** Texto do escopo nas mensagens, por exemplo "emitidas em" ou "recebidas com competência em". */
    private String rotulo = "emitidas em";

    MonthlyReconciliation comRotulo(String rotulo) {
        this.rotulo = Objects.requireNonNull(rotulo, "rotulo");
        return this;
    }

    MonthlyReconciliation(AdnSource adn, SiegSource sieg, NfseNacionalParser parser, int maxConfirmations) {
        this.adn = Objects.requireNonNull(adn, "adn");
        this.sieg = Objects.requireNonNull(sieg, "sieg");
        this.parser = Objects.requireNonNull(parser, "parser");
        this.maxConfirmations = maxConfirmations;
    }

    Outcome run(Cnpj empresa, YearMonth mes, ZoneId zona) {
        AdnInventory adnInventory = adn.read(empresa, mes, zona);
        SiegInventory siegInventory = sieg.read(empresa, mes, zona);

        SourceInventory referencia = adnInventory.completo()
                ? SourceInventory.completo(ADN, items(adnInventory.notas(), adnInventory.chavesCanceladas(), zona))
                : SourceInventory.incompleto(ADN, adnInventory.motivoIncompleto(),
                        items(adnInventory.notas(), adnInventory.chavesCanceladas(), zona));
        SourceInventory destino = siegInventory.completo()
                ? SourceInventory.completo(SIEG, items(siegInventory.notas(), Set.of(), zona))
                : SourceInventory.incompleto(SIEG, siegInventory.motivoIncompleto(),
                        items(siegInventory.notas(), Set.of(), zona));
        ReconciliationResult resultado = ReconciliationEngine.compare(referencia, destino);

        Map<String, Confirmation> confirmacoes = confirm(resultado);
        Map<String, NfseDocument> porChave = new HashMap<>();
        siegInventory.notas().forEach(n -> porChave.putIfAbsent(n.chaveAcesso(), n));
        adnInventory.notas().forEach(n -> porChave.put(n.chaveAcesso(), n));
        List<String> avisos = avisos(resultado, confirmacoes, porChave, mes, zona);
        Map<String, MunicipalNfse> espelhos = new java.util.LinkedHashMap<>();
        List<MunicipalNfse> semPar = pairMunicipal(adnInventory.notas(), siegInventory.municipais(), zona, espelhos);
        for (MunicipalNfse m : semPar) {
            avisos.add("AVISO: NFS-e municipal nº " + m.numero() + ", emitida em "
                    + (m.dataEmissao() == null ? "?" : DATA.format(m.dataEmissao())) + ", valor "
                    + (m.valorServico() == null ? "?" : moeda(m.valorServico()))
                    + ", está no SIEG no layout da prefeitura e não corresponde a nenhuma NFS-e do Ambiente Nacional.");
        }
        if (!siegInventory.municipais().isEmpty() && semPar.isEmpty()) {
            avisos.add("INFO: o SIEG também guarda " + siegInventory.municipais().size()
                    + " espelho(s) municipal(is) (layout da prefeitura) das notas nacionais; todos correspondem a uma NFS-e nacional.");
        }
        return new Outcome(adnInventory, siegInventory, resultado, List.copyOf(confirmacoes.values()), avisos,
                espelhos, semPar);
    }

    /**
     * Liga cada NFS-e municipal (sem chave nacional) a uma nota nacional com o mesmo prestador, data de emissão,
     * valor do serviço e tomador. É uma correspondência provável, não identidade fiscal: serve para explicar o
     * espelho municipal, nunca para dar a nota nacional como presente no SIEG.
     */
    static List<MunicipalNfse> pairMunicipal(List<NfseDocument> nacionais, List<MunicipalNfse> municipais, ZoneId zona,
            Map<String, MunicipalNfse> pares) {
        List<MunicipalNfse> semPar = new ArrayList<>();
        java.util.Set<String> usadas = new java.util.HashSet<>();
        for (MunicipalNfse m : municipais) {
            NfseDocument par = nacionais.stream()
                    .filter(n -> !usadas.contains(n.chaveAcesso()))
                    .filter(n -> n.prestador().equals(m.prestador()))
                    .filter(n -> n.dataEmissao().atZoneSameInstant(zona).toLocalDate().equals(m.dataEmissao()))
                    .filter(n -> n.valorServico() != null && m.valorServico() != null
                            && n.valorServico().compareTo(m.valorServico()) == 0)
                    .filter(n -> n.tomador() == null || m.tomador() == null || n.tomador().equals(m.tomador()))
                    .findFirst().orElse(null);
            if (par == null) {
                semPar.add(m);
            } else {
                usadas.add(par.chaveAcesso());
                pares.put(par.chaveAcesso(), m);
            }
        }
        return semPar;
    }

    private static List<InventoryItem> items(List<NfseDocument> notas, Set<String> canceladas, ZoneId zona) {
        return notas.stream().map(n -> new InventoryItem(n.chaveAcesso(), n.numero(), n.prestador(), n.tomador(),
                n.dataEmissao().atZoneSameInstant(zona).toLocalDate(), n.competencia(), n.valorServico(),
                n.valorLiquido(), canceladas.contains(n.chaveAcesso()), n.sha256())).toList();
    }

    private Map<String, Confirmation> confirm(ReconciliationResult resultado) {
        Map<String, Confirmation> out = new java.util.LinkedHashMap<>();
        for (Discrepancy d : resultado.diferencas()) {
            if (d.tipo() != Discrepancy.Type.AUSENTE_NO_DESTINO || out.size() >= maxConfirmations) {
                continue;
            }
            String status;
            try {
                List<byte[]> xmls = sieg.byKey(d.chaveAcesso());
                status = xmls.stream().anyMatch(x -> sameKey(x, d.chaveAcesso()))
                        ? "ENCONTRADA_POR_CHAVE"
                        : "AUSENTE_CONFIRMADA";
            } catch (RuntimeException e) {
                status = "NAO_CONFIRMADA: " + e.getMessage();
            }
            out.put(d.chaveAcesso(), new Confirmation(d.chaveAcesso(), status));
        }
        return out;
    }

    private boolean sameKey(byte[] xml, String chave) {
        try {
            return parser.parse(xml).chaveAcesso().equals(chave);
        } catch (InvalidFiscalXmlException e) {
            return false;
        }
    }

    private List<String> avisos(ReconciliationResult r, Map<String, Confirmation> confirmacoes,
            Map<String, NfseDocument> porChave, YearMonth mes, ZoneId zona) {
        List<String> avisos = new ArrayList<>();
        String periodo = mes.getMonth().getDisplayName(TextStyle.FULL, PT_BR) + "/" + mes.getYear();
        if (r.status() == ReconciliationResult.Status.INCONCLUSIVA) {
            avisos.add("AVISO: conciliação de " + periodo + " INCONCLUSIVA. " + String.join(" | ",
                    r.motivosInconclusiva()) + ". As diferenças listadas são provisórias.");
        }
        for (Discrepancy d : r.diferencas()) {
            String nota = descreve(d, porChave.get(d.chaveAcesso()), zona);
            switch (d.tipo()) {
                case AUSENTE_NO_DESTINO -> {
                    Confirmation c = confirmacoes.get(d.chaveAcesso());
                    String sufixo = c == null ? ""
                            : switch (c.resultado().split(":")[0]) {
                                case "AUSENTE_CONFIRMADA" -> " Ausência confirmada na consulta por chave.";
                                case "ENCONTRADA_POR_CHAVE" -> " Porém o SIEG a devolveu na consulta por chave:"
                                        + " o filtro por data de emissão do SIEG não a incluiu.";
                                default -> " A consulta por chave não pôde confirmar (" + c.resultado() + ").";
                            };
                    avisos.add("AVISO: " + nota + " está no Ambiente Nacional e NÃO está no SIEG." + sufixo);
                }
                case AUSENTE_NO_DESTINO_CANCELADA -> avisos.add("INFO: " + nota
                        + " foi cancelada no Ambiente Nacional e não está no SIEG.");
                case EXCLUSIVO_DO_DESTINO -> avisos.add("AVISO: " + nota + " está no SIEG e não foi localizada no"
                        + " Ambiente Nacional. Fica em investigação; nada será excluído.");
                case CAMPO_DIVERGENTE -> avisos.add("AVISO: " + nota + " com " + d.campo()
                        + " divergente: Ambiente Nacional = " + d.valorReferencia() + ", SIEG = " + d.valorDestino() + ".");
                case CANCELADA_NA_REFERENCIA -> avisos.add("INFO: " + nota
                        + " está cancelada no Ambiente Nacional; confirme a situação no SIEG.");
                case DUPLICADO_NA_FONTE -> avisos.add("AVISO: " + nota + " aparece mais de uma vez em "
                        + d.valorReferencia() + ".");
                case XML_DIFERENTE -> avisos.add("INFO: " + nota
                        + " tem os mesmos dados nas duas fontes, mas o arquivo XML não é idêntico byte a byte.");
            }
        }
        if (r.semPendencias()) {
            avisos.add("OK: as " + r.totalReferencia() + " NFS-e " + rotulo + " " + periodo
                    + " no Ambiente Nacional estão no SIEG, com os mesmos dados.");
        }
        return avisos;
    }

    private static String descreve(Discrepancy d, NfseDocument nota, ZoneId zona) {
        StringBuilder text = new StringBuilder("NFS-e nº ").append(d.numero() == null ? "?" : d.numero())
                .append(" (chave ").append(d.chaveAcesso()).append(')');
        if (nota != null) {
            text.append(", emitida em ").append(DATA.format(nota.dataEmissao().atZoneSameInstant(zona)))
                    .append(", valor ").append(moeda(nota.valorServico()));
        }
        return text.toString();
    }

    private static String moeda(BigDecimal valor) {
        return NumberFormat.getCurrencyInstance(PT_BR).format(valor);
    }
}
