package com.flashsale.order.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Contact;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.parameters.Parameter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class OpenApiConfig {

    @Bean
    public OpenAPI flashSaleOpenApi() {
        return new OpenAPI()
                .info(new Info()
                        .title("Flash Sale & Payment Processing Platform - Order Service")
                        .description("APIs for product management, order placement under inventory contention, " +
                                "and asynchronous, idempotent payment initiation.")
                        .version("v1.0.0")
                        .contact(new Contact().name("Flash Sale Platform")));
    }
}
