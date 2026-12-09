package com.fiscalaudit.worker.reconcile;

import com.fiscalaudit.fiscaldocuments.domain.MunicipalNfse;
import com.fiscalaudit.fiscaldocuments.domain.NfseDocument;
import java.math.BigDecimal;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Somas de valores por fonte, em {@link BigDecimal} e gravadas como texto sem notação científica.
 *
 * <p>As NFS-e com evento de cancelamento no Ambiente Nacional são somadas à parte: o total "válido" é o que
 * interessa para o faturamento. As notas do SIEG usam o valor do XML do próprio SIEG.
 */
final class AuditTotals {

    private AuditTotals() {
    }

    static Map<String, Object> of(MonthlyReconciliation.Outcome o) {
        Set<String> canceladas = o.adn().chavesCanceladas();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("ambienteNacional", national(o.adn().notas(), canceladas));
        out.put("sieg", national(o.sieg().notas(), canceladas));
        out.put("espelhosMunicipais", municipal(o.sieg().municipais()));
        return out;
    }

    static Map<String, Object> national(Collection<NfseDocument> notas, Set<String> canceladas) {
        List<NfseDocument> validas = notas.stream().filter(n -> !canceladas.contains(n.chaveAcesso())).toList();
        List<NfseDocument> canc = notas.stream().filter(n -> canceladas.contains(n.chaveAcesso())).toList();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("quantidade", notas.size());
        out.put("valorServico", sum(notas.stream().map(NfseDocument::valorServico).toList()));
        out.put("valorLiquido", sum(notas.stream().map(NfseDocument::valorLiquido).toList()));
        out.put("quantidadeValidas", validas.size());
        out.put("valorServicoValidas", sum(validas.stream().map(NfseDocument::valorServico).toList()));
        out.put("valorLiquidoValidas", sum(validas.stream().map(NfseDocument::valorLiquido).toList()));
        out.put("quantidadeCanceladas", canc.size());
        out.put("valorServicoCanceladas", sum(canc.stream().map(NfseDocument::valorServico).toList()));
        return out;
    }

    static Map<String, Object> municipal(Collection<MunicipalNfse> notas) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("quantidade", notas.size());
        out.put("valorServico", sum(notas.stream().map(MunicipalNfse::valorServico).toList()));
        out.put("quantidadeCanceladas", notas.stream().filter(MunicipalNfse::cancelada).count());
        return out;
    }

    /** Soma ignorando valores ausentes (por exemplo, vLiq não informado). */
    static String sum(List<BigDecimal> values) {
        BigDecimal total = BigDecimal.ZERO;
        for (BigDecimal v : values) {
            if (v != null) total = total.add(v);
        }
        return total.setScale(Math.max(2, total.scale()), java.math.RoundingMode.UNNECESSARY).toPlainString();
    }
}
