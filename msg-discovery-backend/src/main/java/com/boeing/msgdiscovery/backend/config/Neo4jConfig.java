package com.boeing.msgdiscovery.backend.config;

import lombok.extern.slf4j.Slf4j;
import org.neo4j.driver.AuthTokens;
import org.neo4j.driver.Driver;
import org.neo4j.driver.GraphDatabase;
import org.neo4j.driver.Session;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Neo4J connection and schema setup.
 *
 * <p>We use the bare driver rather than Spring Data Neo4J. The discovery graph hangs five
 * different relationship types off the File node, several of them carrying properties, and
 * writes arrive as large batches from a scan. Hand-written {@code UNWIND ... MERGE} is both
 * clearer and an order of magnitude faster here than round-tripping through an object
 * mapper - and every query in this application is Cypher anyway.
 */
@Configuration
@Slf4j
public class Neo4jConfig {

    @Value("${neo4j.uri:bolt://localhost:7687}")
    private String uri;

    @Value("${neo4j.username:}")
    private String username;

    @Value("${neo4j.password:}")
    private String password;

    /**
     * The driver is a long-lived, thread-safe connection pool - one per application.
     * Authentication is optional so local Docker runs can use {@code NEO4J_AUTH=none}.
     */
    @Bean(destroyMethod = "close")
    public Driver neo4jDriver() {
        log.info("Connecting to Neo4J at {}", uri);
        return (username == null || username.isBlank())
            ? GraphDatabase.driver(uri, AuthTokens.none())
            : GraphDatabase.driver(uri, AuthTokens.basic(username, password));
    }

    /**
     * Constraints and indexes, created at startup.
     *
     * <p>The uniqueness constraints are not decoration: every write in
     * {@code GraphPopulatorService} is a {@code MERGE} on these keys, and without a backing
     * index each MERGE degenerates into a label scan. On a repository with tens of
     * thousands of findings that is the difference between a scan that takes seconds and
     * one that takes many minutes.
     */
    @Bean
    public SchemaInitializer neo4jSchemaInitializer(Driver driver) {
        return new SchemaInitializer(driver);
    }

    /** Runs once at context startup; failures are logged, never fatal. */
    static class SchemaInitializer {

        private static final String[] STATEMENTS = {
            "CREATE CONSTRAINT system_id IF NOT EXISTS FOR (s:MessagingSystem) REQUIRE s.id IS UNIQUE",
            "CREATE CONSTRAINT file_path IF NOT EXISTS FOR (f:File) REQUIRE f.path IS UNIQUE",
            "CREATE CONSTRAINT wrapper_fqn IF NOT EXISTS FOR (w:Wrapper) REQUIRE w.fqn IS UNIQUE",
            "CREATE CONSTRAINT project_root IF NOT EXISTS FOR (p:Project) REQUIRE p.rootPath IS UNIQUE",
            "CREATE CONSTRAINT destination_key IF NOT EXISTS FOR (d:Destination) REQUIRE d.key IS UNIQUE",
            "CREATE INDEX file_name IF NOT EXISTS FOR (f:File) ON (f.fileName)",
            "CREATE INDEX file_module IF NOT EXISTS FOR (f:File) ON (f.module)",
            "CREATE INDEX file_type IF NOT EXISTS FOR (f:File) ON (f.fileType)",
            "CREATE INDEX destination_name IF NOT EXISTS FOR (d:Destination) ON (d.name)",
            "CREATE INDEX evidence_kind IF NOT EXISTS FOR (e:Evidence) ON (e.kind)",
            "CREATE INDEX wrapper_name IF NOT EXISTS FOR (w:Wrapper) ON (w.simpleName)"
        };

        SchemaInitializer(Driver driver) {
            try (Session session = driver.session()) {
                for (String statement : STATEMENTS) {
                    session.run(statement);
                }
                log.info("Neo4J schema ready ({} constraints and indexes)", STATEMENTS.length);
            } catch (Exception e) {
                // A backend that cannot reach Neo4J at boot should still start, so the
                // health endpoint can report the problem rather than the pod crash-looping.
                log.warn("Could not initialise Neo4J schema: {}", e.getMessage());
            }
        }
    }
}
