package com.boeing.msgdiscovery.backend.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import lombok.Builder;

import java.util.List;
import java.util.Map;

/**
 * The query API's payloads, grouped together because they are only ever used as a set.
 */
public final class QueryDtos {

    private QueryDtos() {
    }

    /** A curated question about the estate, with the Cypher that answers it. */
    @Builder
    @Schema(description = "A pre-built query")
    public record PreCannedQuery(

        @Schema(description = "Stable id used to run it", example = "hidden-dependencies")
        String id,

        @Schema(description = "Short title", example = "Hidden Dependencies")
        String name,

        @Schema(description = "What question this answers and why it matters")
        String description,

        @Schema(description = "INVENTORY, WRAPPERS, DESTINATIONS, MIGRATION or EVIDENCE")
        String category,

        @Schema(description = "The Cypher, shown in the editor so users can adapt it")
        String cypher
    ) {}

    /** An ad-hoc Cypher query. Read-only; writes are rejected before execution. */
    @Schema(description = "Ad-hoc Cypher to execute")
    public record QueryRequest(

        @NotBlank(message = "cypher is required")
        @Schema(description = "A read-only Cypher query",
                example = "MATCH (f:File)-[:USES]->(s:MessagingSystem {id:'ACTIVEMQ'}) RETURN f.path LIMIT 25",
                requiredMode = Schema.RequiredMode.REQUIRED)
        String cypher
    ) {}

    /**
     * A tabular result. Column order comes from the query itself, and rows are plain maps,
     * so the frontend can render any query without knowing its shape in advance.
     */
    @Builder
    @Schema(description = "Query results as a table")
    public record QueryResponse(

        boolean success,

        @Schema(description = "Message when success is false")
        String error,

        @Schema(description = "Column names, in the order the query returned them")
        List<String> columns,

        @Schema(description = "One map per row, keyed by column name")
        List<Map<String, Object>> rows,

        int rowCount,

        @Schema(description = "Server-side execution time in milliseconds")
        long executionTimeMillis
    ) {

        public static QueryResponse failure(String message) {
            return QueryResponse.builder().success(false).error(message).build();
        }
    }
}
