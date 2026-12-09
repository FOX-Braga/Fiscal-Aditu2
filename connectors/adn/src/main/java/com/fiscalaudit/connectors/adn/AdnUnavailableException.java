package com.fiscalaudit.connectors.adn;

/** O ADN não respondeu de forma utilizável: falha de rede, timeout, HTTP inesperado ou corpo ilegível. */
public final class AdnUnavailableException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public AdnUnavailableException(String message) {
        super(message);
    }

    public AdnUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
