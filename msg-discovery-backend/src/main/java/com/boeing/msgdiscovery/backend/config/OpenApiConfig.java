package com.boeing.msgdiscovery.backend.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Contact;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.info.License;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Swagger UI metadata. Served at {@code /swagger-ui.html}. */
@Configuration
public class OpenApiConfig {

    @Bean
    public OpenAPI messagingDiscoveryOpenApi() {
        return new OpenAPI().info(new Info()
            .title("Messaging Discovery API")
            .version("1.0.0")
            .description("""
                Discovers which messaging systems a Java codebase depends on, which files
                define them, which files use them, and what home-grown wrappers sit in
                between - then stores the whole picture as a Neo4J graph.

                **Recognised systems:** ActiveMQ, Kafka, JBossMQ/HornetQ, RabbitMQ,
                IBM MQ, vendor-neutral JMS, and in-house (Home-Grown) abstractions.

                **Typical flow**
                1. `POST /api/scan` (or `GET /api/scan/stream` for live progress)
                2. `GET /api/query/precanned` to see the curated questions
                3. `GET /api/query/precanned/{id}` to run one
                4. `POST /api/query/execute` for your own Cypher

                All query endpoints are read-only.
                """)
            .contact(new Contact().name("Messaging Discovery"))
            .license(new License().name("Internal")));
    }
}
