package com.fiscalaudit.api;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/** Processo da API: atende o painel, valida permissões e enfileira comandos. */
@SpringBootApplication
public class FiscalAuditApiApplication {

    public static void main(String[] args) {
        SpringApplication.run(FiscalAuditApiApplication.class, args);
    }
}
