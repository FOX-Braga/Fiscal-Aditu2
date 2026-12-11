package com.fiscalaudit.api.access;

import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

/**
 * Recusa entradas inválidas com 400 sem registrar o valor recebido.
 *
 * <p>Sem este tratamento, o Spring registra em WARN o "valor rejeitado" de cada campo. Isso gravava
 * em texto puro a senha curta de um novo usuário local e qualquer texto enviado por um atacante,
 * inclusive quebras de linha capazes de forjar linhas de log. Aqui só os nomes dos campos são
 * registrados. O corpo da resposta continua vazio, como antes.
 */
@Profile("identity")
@RestControllerAdvice(assignableTypes = AccessController.class)
class AccessErrors {
    private static final Logger LOG = LoggerFactory.getLogger("fiscal-audit.validacao");

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ResponseEntity<Void> invalidBody(MethodArgumentNotValidException error) {
        List<String> fields = error.getBindingResult().getFieldErrors().stream()
                .map(field -> field.getField()).distinct().sorted().toList();
        LOG.info("Requisição recusada na validação. Campos: {}", fields);
        return ResponseEntity.badRequest().build();
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    ResponseEntity<Void> invalidParameter(MethodArgumentTypeMismatchException error) {
        LOG.info("Requisição recusada: parâmetro '{}' em formato inválido.", error.getName());
        return ResponseEntity.badRequest().build();
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<Void> unreadableBody(HttpMessageNotReadableException error) {
        LOG.info("Requisição recusada: corpo ilegível.");
        return ResponseEntity.badRequest().build();
    }
}
