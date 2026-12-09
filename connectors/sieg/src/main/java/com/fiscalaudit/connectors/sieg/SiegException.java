package com.fiscalaudit.connectors.sieg;

/** Resposta do SIEG inutilizável: falha de rede, HTTP de erro, limite excedido ou formato inesperado. */
public final class SiegException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final int httpStatus;

    public SiegException(String message, int httpStatus) {
        super(message);
        this.httpStatus = httpStatus;
    }

    public SiegException(String message, Throwable cause) {
        super(message, cause);
        this.httpStatus = 0;
    }

    /** HTTP recebido; 0 quando não houve resposta. */
    public int httpStatus() {
        return httpStatus;
    }
}
