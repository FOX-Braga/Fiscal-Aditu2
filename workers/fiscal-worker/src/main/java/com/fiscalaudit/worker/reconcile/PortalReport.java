package com.fiscalaudit.worker.reconcile;

import com.fiscalaudit.fiscaldocuments.domain.NfseDocument;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Dados do "Relatório de NFSe" no formato do Portal Nacional, montados só com os campos dos XMLs originais
 * distribuídos pelo ADN (nada é recalculado a partir de PDF). Valores somados em {@link BigDecimal}.
 *
 * <p>ISSQN: {@code tpRetISSQN} 1 = não retido; 2 e 3 = retido (tomador ou intermediário), conforme o leiaute
 * nacional. Notas canceladas aparecem nas linhas, marcadas, e ficam fora dos resumos.
 */
final class PortalReport {

    static final String[] SOMADOS = {"vServ", "vTotalRet", "vDescIncond", "vDescCond", "vDR", "vLiq", "vRetCP",
        "vRetIRRF", "vRetCSLL", "vISSQN", "vPis", "vCofins", "vIBSUF", "vIBSMun", "vCBS", "vIBSSN", "vCBSSN"};

    private PortalReport() {
    }

    static Map<String, Object> of(List<NfseDocument> notas, Set<String> canceladas) {
        List<NfseDocument> ordenadas = new ArrayList<>(notas);
        ordenadas.sort(Comparator.comparing(PortalReport::numero).thenComparing(NfseDocument::chaveAcesso));
        List<Map<String, Object>> linhas = new ArrayList<>();
        Map<String, BigDecimal> soma = new LinkedHashMap<>();
        for (String campo : SOMADOS) soma.put(campo, BigDecimal.ZERO);
        BigDecimal issRetido = BigDecimal.ZERO;
        BigDecimal issNaoRetido = BigDecimal.ZERO;
        int validas = 0;
        for (NfseDocument n : ordenadas) {
            boolean cancelada = canceladas.contains(n.chaveAcesso());
            Map<String, Object> linha = new LinkedHashMap<>();
            linha.put("chave", n.chaveAcesso());
            linha.put("cancelada", cancelada);
            linha.putAll(n.campos());
            linha.putIfAbsent("vServ", n.valorServico().toPlainString());
            linhas.add(linha);
            if (cancelada) continue;
            validas++;
            for (String campo : SOMADOS) soma.merge(campo, decimal(n.campos().get(campo)), BigDecimal::add);
            BigDecimal iss = decimal(n.campos().get("vISSQN"));
            String tpRet = n.campos().get("tpRetISSQN");
            if ("2".equals(tpRet) || "3".equals(tpRet)) issRetido = issRetido.add(iss);
            else issNaoRetido = issNaoRetido.add(iss);
        }
        if (soma.get("vServ").signum() == 0) {
            soma.put("vServ", ordenadas.stream().filter(n -> !canceladas.contains(n.chaveAcesso()))
                    .map(NfseDocument::valorServico).reduce(BigDecimal.ZERO, BigDecimal::add));
        }
        BigDecimal descontos = soma.get("vDescIncond").add(soma.get("vDescCond")).add(soma.get("vDR"));
        BigDecimal ibsCbs = soma.get("vIBSUF").add(soma.get("vIBSMun")).add(soma.get("vCBS"))
                .add(soma.get("vIBSSN")).add(soma.get("vCBSSN"));

        Map<String, Object> totais = new LinkedHashMap<>();
        totais.put("vServ", s(soma.get("vServ")));
        totais.put("vTotalRet", s(soma.get("vTotalRet")));
        totais.put("descontos", s(descontos));
        totais.put("vLiq", s(soma.get("vLiq")));
        Map<String, Object> retencoes = new LinkedHashMap<>();
        retencoes.put("vRetCP", s(soma.get("vRetCP")));
        retencoes.put("vRetIRRF", s(soma.get("vRetIRRF")));
        retencoes.put("vRetCSLL", s(soma.get("vRetCSLL")));
        retencoes.put("issqnRetido", s(issRetido));
        Map<String, Object> impostos = new LinkedHashMap<>();
        impostos.put("issqnNaoRetido", s(issNaoRetido));
        impostos.put("pisCofins", s(soma.get("vPis").add(soma.get("vCofins"))));
        for (String campo : new String[] {"vIBSUF", "vIBSMun", "vCBS", "vIBSSN", "vCBSSN"}) {
            impostos.put(campo, s(soma.get(campo)));
        }
        impostos.put("totalIbsCbs", s(ibsCbs));

        Map<String, Object> resumo = new LinkedHashMap<>();
        resumo.put("quantidade", ordenadas.size());
        resumo.put("quantidadeValidas", validas);
        resumo.put("quantidadeCanceladas", ordenadas.size() - validas);
        resumo.put("totais", totais);
        resumo.put("retencoes", retencoes);
        resumo.put("impostos", impostos);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("fonte", "XMLs originais distribuídos pelo Ambiente Nacional (ADN)");
        out.put("resumo", resumo);
        out.put("linhas", linhas);
        return out;
    }

    private static long numero(NfseDocument n) {
        try {
            return n.numero() == null ? Long.MAX_VALUE : Long.parseLong(n.numero());
        } catch (NumberFormatException e) {
            return Long.MAX_VALUE;
        }
    }

    private static BigDecimal decimal(String value) {
        if (value == null || value.isBlank()) return BigDecimal.ZERO;
        try {
            return new BigDecimal(value.trim());
        } catch (NumberFormatException e) {
            // Não some zero em silêncio: um valor ilegível invalida o resumo.
            throw new IllegalStateException("Valor ilegível no XML da NFS-e: " + value, e);
        }
    }

    private static String s(BigDecimal value) {
        return value.setScale(Math.max(2, value.scale()), java.math.RoundingMode.UNNECESSARY).toPlainString();
    }
}
