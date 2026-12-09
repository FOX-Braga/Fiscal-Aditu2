package com.fiscalaudit.fiscaldocuments.xml;

import com.fiscalaudit.fiscaldocuments.domain.InvalidFiscalXmlException;
import com.fiscalaudit.fiscaldocuments.domain.NfseDocument;
import java.math.BigDecimal;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.HexFormat;
import java.util.regex.Pattern;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;

/**
 * Lê uma NFS-e do padrão nacional ({@code <NFSe>} no namespace {@code http://www.sped.fazenda.gov.br/nfse}).
 *
 * <p>Caminhos usados (confirmados em XML real distribuído pelo ADN em 09/12/2026):
 * {@code infNFSe/@Id}, {@code infNFSe/nNFSe}, {@code infNFSe/cStat}, {@code infNFSe/emit/CNPJ},
 * {@code infNFSe/valores/vLiq}, {@code infNFSe/DPS/infDPS/dhEmi}, {@code .../dCompet},
 * {@code .../prest/CNPJ|CPF}, {@code .../toma/CNPJ|CPF|NIF}, {@code .../valores/vServPrest/vServ}.
 * O parser não altera nem reescreve o XML.
 */
public final class NfseNacionalParser {

    public static final String NAMESPACE = "http://www.sped.fazenda.gov.br/nfse";
    private static final Pattern ID = Pattern.compile("^NFS(\\d{50})$");
    private static final Pattern DECIMAL = Pattern.compile("^-?\\d{1,15}(\\.\\d{1,10})?$");

    /** Indica se o XML é uma NFS-e nacional, sem lançar exceção (útil para separar eventos e outros layouts). */
    public boolean isNfseNacional(byte[] xml) {
        try {
            Element root = SecureXml.parse(xml).getDocumentElement();
            return "NFSe".equals(root.getLocalName()) && NAMESPACE.equals(root.getNamespaceURI());
        } catch (InvalidFiscalXmlException e) {
            return false;
        }
    }

    public NfseDocument parse(byte[] xml) {
        Document document = SecureXml.parse(xml);
        Element root = document.getDocumentElement();
        if (!"NFSe".equals(root.getLocalName()) || !NAMESPACE.equals(root.getNamespaceURI())) {
            throw new InvalidFiscalXmlException("O XML não é uma NFS-e do padrão nacional (raiz <"
                    + root.getLocalName() + ">).");
        }
        Element inf = required(root, "infNFSe");
        var id = ID.matcher(inf.getAttribute("Id"));
        if (!id.matches()) {
            throw new InvalidFiscalXmlException("Atributo Id da NFS-e fora do formato NFS + 50 dígitos.");
        }
        Element dps = required(required(inf, "DPS"), "infDPS");
        Element prest = required(dps, "prest");
        String prestador = firstText(prest, "CNPJ", "CPF");
        if (prestador == null) {
            Element emit = child(inf, "emit");
            prestador = emit == null ? null : firstText(emit, "CNPJ", "CPF");
        }
        if (prestador == null) {
            throw new InvalidFiscalXmlException("NFS-e sem CNPJ/CPF do prestador.");
        }
        Element toma = child(dps, "toma");
        Element valoresDps = required(dps, "valores");
        Element vServPrest = required(valoresDps, "vServPrest");
        Element valoresNfse = child(inf, "valores");

        return new NfseDocument(
                id.group(1),
                text(child(inf, "nNFSe")),
                prestador,
                toma == null ? null : firstText(toma, "CNPJ", "CPF", "NIF"),
                dateTime(requiredText(dps, "dhEmi")),
                date(text(child(dps, "dCompet"))),
                money(requiredText(vServPrest, "vServ"), "vServ"),
                valoresNfse == null ? null : optionalMoney(text(child(valoresNfse, "vLiq")), "vLiq"),
                text(child(inf, "cStat")),
                sha256(xml));
    }

    public static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 indisponível.", e);
        }
    }

    private static Element child(Element parent, String localName) {
        for (Node node = parent.getFirstChild(); node != null; node = node.getNextSibling()) {
            if (node instanceof Element element && localName.equals(element.getLocalName())) {
                return element;
            }
        }
        return null;
    }

    private static Element required(Element parent, String localName) {
        Element element = child(parent, localName);
        if (element == null) {
            throw new InvalidFiscalXmlException("Elemento obrigatório ausente: " + localName + ".");
        }
        return element;
    }

    private static String text(Element element) {
        if (element == null) {
            return null;
        }
        String value = element.getTextContent().trim();
        return value.isEmpty() ? null : value;
    }

    private static String requiredText(Element parent, String localName) {
        String value = text(child(parent, localName));
        if (value == null) {
            throw new InvalidFiscalXmlException("Campo obrigatório vazio: " + localName + ".");
        }
        return value;
    }

    private static String firstText(Element parent, String... localNames) {
        for (String name : localNames) {
            String value = text(child(parent, name));
            if (value != null) {
                return value;
            }
        }
        return null;
    }

    private static OffsetDateTime dateTime(String value) {
        try {
            return OffsetDateTime.parse(value);
        } catch (DateTimeParseException e) {
            throw new InvalidFiscalXmlException("dhEmi fora do formato data-hora com fuso.", e);
        }
    }

    private static LocalDate date(String value) {
        if (value == null) {
            return null;
        }
        try {
            return LocalDate.parse(value);
        } catch (DateTimeParseException e) {
            throw new InvalidFiscalXmlException("dCompet fora do formato AAAA-MM-DD.", e);
        }
    }

    private static BigDecimal money(String value, String field) {
        if (!DECIMAL.matcher(value).matches()) {
            throw new InvalidFiscalXmlException("Valor monetário inválido em " + field + ".");
        }
        return new BigDecimal(value);
    }

    private static BigDecimal optionalMoney(String value, String field) {
        return value == null ? null : money(value, field);
    }
}
