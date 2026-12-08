package com.fiscalaudit.shared;

/**
 * Violação de uma regra de validação do domínio.
 *
 * <p>As mensagens não repetem o valor recebido, para que dados fiscais ou pessoais não sejam
 * propagados para logs por meio de exceções.
 */
public class DomainValidationException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public DomainValidationException(String message) {
        super(message);
    }

    public DomainValidationException(String message, Throwable cause) {
        super(message, cause);
    }
}
