package com.upo.pissir.occ.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Documentazione interattiva delle API REST su /api-docs.html. */
@Configuration
public class OpenApiConfig {

    @Bean
    OpenAPI documentazione() {
        return new OpenAPI().info(new Info()
                .title("PISSIR - Centrale Operativa")
                .version("1.0")
                .description("API REST per il monitoraggio del traffico ferroviario. Autenticazione tramite "
                        + "POST /api/auth/login (cookie di sessione HttpOnly)."));
    }
}
