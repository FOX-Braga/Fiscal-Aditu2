package com.fiscalaudit.connectors.adn;

/**
 * O ADN não respondeu de forma utilizável: falha de rede, timeout, HTTP inesperado ou corpo ilegível.
 *
 * <p>{@link #transitoria()} indica falha que pode passar sozinha (conexão encerrada sem resposta, timeout,
 * HTTP 429 ou 5xx). Como a consulta é um GET somente leitura, repeti-la não altera nada no ADN.
 */
public final class AdnUnavailableException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final boolean transitoria;

    public AdnUnavailableException(String message) {
        this(message, null, false);
    }

    public AdnUnavailableException(String message, Throwable cause) {
        this(message, cause, false);
    }

    private AdnUnavailableException(String message, Throwable cause, boolean transitoria) {
        super(message, cause);
        this.transitoria = transitoria;
    }

    /** Falha que justifica nova tentativa limitada da mesma consulta. */
    public static AdnUnavailableException transitoria(String message, Throwable cause) {
        return new AdnUnavailableException(message, cause, true);
    }

    public boolean transitoria() {
        return transitoria;
    }
}
