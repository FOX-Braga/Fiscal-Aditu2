package com.fiscalaudit.worker;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.Profiles;

/**
 * Processo de background: consumo de filas (perfil {@code worker}) e agendamento Quartz
 * (perfil {@code scheduler}). É o único processo que usará conectores e certificados.
 * O perfil {@code reconcile-once} executa uma conciliação de leitura e encerra com o código do resultado.
 */
@SpringBootApplication
public class FiscalWorkerApplication {

    public static void main(String[] args) {
        ConfigurableApplicationContext context = SpringApplication.run(FiscalWorkerApplication.class, args);
        if (context.getEnvironment().acceptsProfiles(Profiles.of("reconcile-once"))) {
            System.exit(SpringApplication.exit(context));
        }
    }
}
