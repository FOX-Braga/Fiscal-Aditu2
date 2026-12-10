package com.fiscalaudit.fiscaldocuments.xml;

import com.fiscalaudit.fiscaldocuments.domain.InvalidFiscalXmlException;
import com.fiscalaudit.fiscaldocuments.domain.MunicipalNfse;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;

/**
 * Leitor mínimo do layout municipal ABRASF (v1/v2), usado só para reconhecer as NFS-e municipais que o SIEG
 * guarda. Navega por nome local, sem depender do namespace de cada prefeitura. Um arquivo pode ter várias notas.
 */
public final class AbrasfNfseParser {

    private static final String ESPELHO = "nota nacional";

    public boolean isAbrasf(byte[] xml) {
        try {
            String root = SecureXml.parse(xml).getDocumentElement().getLocalName();
            return "ConsultarNfseResposta".equals(root) || "CompNfse".equals(root)
                    || "ConsultarNfseRpsResposta".equals(root) || "ConsultarNfseServicoPrestadoResposta".equals(root);
        } catch (InvalidFiscalXmlException e) {
            return false;
        }
    }

    public List<MunicipalNfse> parse(byte[] xml) {
        Document doc = SecureXml.parse(xml);
        String sha256 = NfseNacionalParser.sha256(xml);
        List<MunicipalNfse> out = new ArrayList<>();
        collect(doc.getDocumentElement(), out, sha256);
        if (out.isEmpty()) {
            throw new InvalidFiscalXmlException("O XML municipal não contém nenhuma NFS-e (CompNfse).");
        }
        return out;
    }

    private void collect(Element node, List<MunicipalNfse> out, String sha256) {
        if ("CompNfse".equals(node.getLocalName())) {
            out.add(read(node, sha256));
            return;
        }
        for (Node child = node.getFirstChild(); child != null; child = child.getNextSibling()) {
            if (child instanceof Element e) collect(e, out, sha256);
        }
    }

    private static MunicipalNfse read(Element comp, String sha256) {
        Element inf = first(comp, "InfNfse");
        if (inf == null) throw new InvalidFiscalXmlException("CompNfse sem InfNfse.");
        String numero = text(child(inf, "Numero"));
        if (numero == null) throw new InvalidFiscalXmlException("NFS-e municipal sem Numero.");
        Element prestador = first(inf, "PrestadorServico");
        if (prestador == null) prestador = first(inf, "Prestador");
        String cnpjPrestador = prestador == null ? null : text(first(prestador, "Cnpj"));
        if (cnpjPrestador == null) cnpjPrestador = text(first(inf, "Cnpj"));
        Element tomadorEl = first(inf, "TomadorServico");
        if (tomadorEl == null) tomadorEl = first(inf, "Tomador");
        String tomador = null;
        if (tomadorEl != null) {
            tomador = text(first(tomadorEl, "Cnpj"));
            if (tomador == null) tomador = text(first(tomadorEl, "Cpf"));
        }
        String emissao = text(child(inf, "DataEmissao"));
        LocalDate data;
        try {
            data = emissao == null || emissao.length() < 10 ? null : LocalDate.parse(emissao.substring(0, 10));
        } catch (DateTimeParseException e) {
            throw new InvalidFiscalXmlException("DataEmissao municipal inválida.");
        }
        Element valores = first(inf, "Valores");
        BigDecimal servico = decimal(valores == null ? null : text(first(valores, "ValorServicos")));
        BigDecimal liquido = decimal(valores == null ? null : text(first(valores, "ValorLiquidoNfse")));
        if (liquido == null) liquido = decimal(text(first(inf, "ValorLiquidoNfse")));
        String outras = text(child(inf, "OutrasInformacoes"));
        boolean espelho = outras != null && outras.toLowerCase(Locale.ROOT).contains(ESPELHO);
        Element sucesso = first(comp, "Sucesso");
        boolean cancelada = sucesso != null && "true".equalsIgnoreCase(text(sucesso));
        String competencia = text(child(inf, "Competencia"));
        LocalDate dataCompetencia;
        try {
            dataCompetencia = competencia == null || competencia.length() < 10 ? null : LocalDate.parse(competencia.substring(0, 10));
        } catch (DateTimeParseException e) {
            throw new InvalidFiscalXmlException("Competencia municipal inválida.");
        }
        return new MunicipalNfse(numero, text(child(inf, "CodigoVerificacao")), cnpjPrestador, tomador, data,
                servico, liquido, espelho, cancelada, sha256, dataCompetencia);
    }

    private static BigDecimal decimal(String value) {
        if (value == null) return null;
        if (!value.matches("-?\\d{1,15}(\\.\\d{1,10})?")) throw new InvalidFiscalXmlException("Valor municipal inválido.");
        return new BigDecimal(value);
    }

    private static Element child(Element parent, String name) {
        for (Node n = parent.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (n instanceof Element e && name.equals(e.getLocalName())) return e;
        }
        return null;
    }

    private static Element first(Element parent, String name) {
        for (Node n = parent.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (n instanceof Element e) {
                if (name.equals(e.getLocalName())) return e;
                Element found = first(e, name);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static String text(Element element) {
        if (element == null) return null;
        String value = element.getTextContent().strip();
        return value.isEmpty() ? null : value;
    }
}
