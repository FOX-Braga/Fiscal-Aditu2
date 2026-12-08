package com.fiscalaudit.worker;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Processo de background: consumo de filas (perfil {@code worker}) e agendamento Quartz
 * (perfil {@code scheduler}). É o único processo que usará conectores e certificados.
 */
@SpringBootApplication
public class FiscalWorkerApplication {

    public static void main(String[] args) {
        SpringApplication.run(FiscalWorkerApplication.class, args);
    }
}
