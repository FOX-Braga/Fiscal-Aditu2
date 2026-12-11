package com.fiscalaudit.fiscaldocuments.xml;

import com.fiscalaudit.fiscaldocuments.domain.ChaveNfe;
import com.fiscalaudit.fiscaldocuments.domain.InvalidFiscalXmlException;
import com.fiscalaudit.fiscaldocuments.domain.NfeDocument;
import com.fiscalaudit.fiscaldocuments.domain.NfeEvento;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.regex.Pattern;
import org.w3c.dom.Element;
import org.w3c.dom.Node;

/**
 * Lê NF-e modelo 55 e seus eventos no namespace {@code http://www.portalfiscal.inf.br/nfe} (leiaute 4.00, MOC 7.0).
 *
 * <p>Raízes aceitas: {@code nfeProc} (NF-e com protocolo), {@code NFe} (sem protocolo), {@code procEventoNFe} e
 * {@code evento}. Caminhos usados, conferidos em XML real do SIEG em 11/12/2026: {@code infNFe/@Id},
 * {@code ide/mod|serie|nNF|dhEmi|tpNF|natOp}, {@code emit/CNPJ|CPF|xNome|enderEmit/UF},
 * {@code dest/CNPJ|CPF|idEstrangeiro|xNome|enderDest/UF}, {@code total/ICMSTot/vNF} e
 * {@code protNFe/infProt/chNFe|cStat|xMotivo|nProt|dhRecbto}. O parser não altera nem reescreve o XML.
 */
public final class NfeParser {

    public static final String NAMESPACE = "http://www.portalfiscal.inf.br/nfe";
    private static final Pattern ID = Pattern.compile("^NFe([0-9A-Z]{44})$");
    private static final Pattern DECIMAL = Pattern.compile("^\\d{1,13}(\\.\\d{1,2})?$");

    public enum Tipo { NOTA, EVENTO, OUTRO }

    /** Classifica o XML pela raiz, sem lançar exceção (XML ilegível ou de outro leiaute é {@code OUTRO}). */
    public Tipo tipo(byte[] xml) {
        try {
            Element root = SecureXml.parse(xml).getDocumentElement();
            if (!NAMESPACE.equals(root.getNamespaceURI())) return Tipo.OUTRO;
            return switch (root.getLocalName()) {
                case "nfeProc", "NFe" -> Tipo.NOTA;
                case "procEventoNFe", "evento" -> Tipo.EVENTO;
                default -> Tipo.OUTRO;
            };
        } catch (InvalidFiscalXmlException e) {
            return Tipo.OUTRO;
        }
    }

    public NfeDocument nota(byte[] xml) {
        Element root = SecureXml.parse(xml).getDocumentElement();
        requireNamespace(root);
        Element nfe;
        Element prot = null;
        switch (root.getLocalName()) {
            case "nfeProc" -> {
                nfe = required(root, "NFe");
                Element protNFe = child(root, "protNFe");
                prot = protNFe == null ? null : required(protNFe, "infProt");
            }
            case "NFe" -> nfe = root;
            default -> throw new InvalidFiscalXmlException("O XML não é uma NF-e (raiz <" + root.getLocalName() + ">).");
        }
        Element inf = required(nfe, "infNFe");
        var id = ID.matcher(inf.getAttribute("Id"));
        if (!id.matches()) {
            throw new InvalidFiscalXmlException("Atributo Id da NF-e fora do formato NFe + 44 posições.");
        }
        ChaveNfe chave = ChaveNfe.of(id.group(1));
        Element ide = required(inf, "ide");
        String modelo = requiredText(ide, "mod");
        if (!"55".equals(modelo) || !"55".equals(chave.modelo())) {
            throw new InvalidFiscalXmlException("Documento de modelo " + modelo + "; esperado NF-e modelo 55.");
        }
        int serie = integer(requiredText(ide, "serie"), "serie");
        long numero = Long.parseLong(digits(requiredText(ide, "nNF"), "nNF"));
        if (serie != chave.serie() || numero != chave.numero()) {
            throw new InvalidFiscalXmlException("Série ou número da NF-e não conferem com a chave de acesso.");
        }
        Element emit = required(inf, "emit");
        String emitente = firstText(emit, "CNPJ", "CPF");
        if (emitente == null) throw new InvalidFiscalXmlException("NF-e sem CNPJ/CPF do emitente.");
        Element dest = child(inf, "dest");
        Element icmsTot = required(required(inf, "total"), "ICMSTot");

        Integer status = null;
        String motivo = null;
        String protocolo = null;
        OffsetDateTime autorizacao = null;
        if (prot != null) {
            String chProt = text(child(prot, "chNFe"));
            if (chProt != null && !chProt.equals(chave.valor())) {
                throw new InvalidFiscalXmlException("O protocolo de autorização é de outra chave de acesso.");
            }
            status = integer(requiredText(prot, "cStat"), "cStat");
            motivo = text(child(prot, "xMotivo"));
            protocolo = text(child(prot, "nProt"));
            String recebimento = text(child(prot, "dhRecbto"));
            autorizacao = recebimento == null ? null : dateTime(recebimento, "dhRecbto");
        }
        return new NfeDocument(chave, serie, numero, dateTime(requiredText(ide, "dhEmi"), "dhEmi"),
                integer(requiredText(ide, "tpNF"), "tpNF"), text(child(ide, "natOp")),
                emitente, text(child(emit, "xNome")), uf(child(emit, "enderEmit")),
                dest == null ? null : firstText(dest, "CNPJ", "CPF", "idEstrangeiro"),
                dest == null ? null : text(child(dest, "xNome")), dest == null ? null : uf(child(dest, "enderDest")),
                money(requiredText(icmsTot, "vNF")), status, motivo, protocolo, autorizacao,
                NfseNacionalParser.sha256(xml));
    }

    public NfeEvento evento(byte[] xml) {
        Element root = SecureXml.parse(xml).getDocumentElement();
        requireNamespace(root);
        Element evento;
        Element retorno = null;
        switch (root.getLocalName()) {
            case "procEventoNFe" -> {
                evento = required(root, "evento");
                Element ret = child(root, "retEvento");
                retorno = ret == null ? null : child(ret, "infEvento");
            }
            case "evento" -> evento = root;
            default -> throw new InvalidFiscalXmlException("O XML não é um evento de NF-e (raiz <" + root.getLocalName() + ">).");
        }
        Element inf = required(evento, "infEvento");
        ChaveNfe chave = ChaveNfe.of(requiredText(inf, "chNFe"));
        String tipo = digits(requiredText(inf, "tpEvento"), "tpEvento");
        Element det = child(inf, "detEvento");
        Integer status = null;
        String protocolo = null;
        if (retorno != null) {
            String chRet = text(child(retorno, "chNFe"));
            if (chRet != null && !chRet.equals(chave.valor())) {
                throw new InvalidFiscalXmlException("O retorno do evento é de outra chave de acesso.");
            }
            String cStat = text(child(retorno, "cStat"));
            status = cStat == null ? null : integer(cStat, "cStat");
            protocolo = text(child(retorno, "nProt"));
        }
        String sequencia = text(child(inf, "nSeqEvento"));
        String data = text(child(inf, "dhEvento"));
        return new NfeEvento(chave, tipo, sequencia == null ? 1 : integer(sequencia, "nSeqEvento"),
                det == null ? null : text(child(det, "descEvento")), data == null ? null : dateTime(data, "dhEvento"),
                status, protocolo, NfseNacionalParser.sha256(xml));
    }

    private static void requireNamespace(Element root) {
        if (!NAMESPACE.equals(root.getNamespaceURI())) {
            throw new InvalidFiscalXmlException("O XML não está no namespace da NF-e.");
        }
    }

    private static String uf(Element endereco) {
        return endereco == null ? null : text(child(endereco, "UF"));
    }

    private static BigDecimal money(String value) {
        if (!DECIMAL.matcher(value).matches()) {
            throw new InvalidFiscalXmlException("Valor vNF fora do formato decimal da NF-e.");
        }
        return new BigDecimal(value);
    }

    private static int integer(String value, String field) {
        return Integer.parseInt(digits(value, field));
    }

    private static String digits(String value, String field) {
        if (!value.matches("\\d{1,9}")) {
            throw new InvalidFiscalXmlException("Campo " + field + " fora do formato numérico.");
        }
        return value;
    }

    private static OffsetDateTime dateTime(String value, String field) {
        try {
            return OffsetDateTime.parse(value);
        } catch (DateTimeParseException e) {
            throw new InvalidFiscalXmlException("Campo " + field + " fora do formato data-hora com fuso.", e);
        }
    }

    private static Element required(Element parent, String localName) {
        Element element = child(parent, localName);
        if (element == null) {
            throw new InvalidFiscalXmlException("Elemento obrigatório ausente: " + localName + ".");
        }
        return element;
    }

    private static String requiredText(Element parent, String localName) {
        String value = text(child(parent, localName));
        if (value == null) {
            throw new InvalidFiscalXmlException("Campo obrigatório ausente: " + localName + ".");
        }
        return value;
    }

    private static String firstText(Element parent, String... localNames) {
        for (String name : localNames) {
            String value = text(child(parent, name));
            if (value != null) return value;
        }
        return null;
    }

    private static Element child(Element parent, String localName) {
        for (Node node = parent.getFirstChild(); node != null; node = node.getNextSibling()) {
            if (node instanceof Element element && localName.equals(element.getLocalName())
                    && NAMESPACE.equals(element.getNamespaceURI())) {
                return element;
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
