package com.inmaytide.orbit.orchestrator.configuration;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class OpenApiConfiguration {

    /** Returns the API metadata for this service. */
    @Bean
    public OpenAPI openAPI() {
        return new OpenAPI()
                .info(new Info()
                        .title("Orbit Orchestrator API")
                        .description("Task management APIs")
                        .version("1.0.0"));
    }
}
