package com.fiscalaudit.fiscaldocuments.domain;

/** XML recusado: malformado, com DTD, fora do layout esperado ou sem campo obrigatório. */
public final class InvalidFiscalXmlException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public InvalidFiscalXmlException(String message) {
        super(message);
    }

    public InvalidFiscalXmlException(String message, Throwable cause) {
        super(message, cause);
    }
}
