package com.boeing.msgdiscovery.backend.controller;

import com.boeing.msgdiscovery.backend.dto.QueryDtos.PreCannedQuery;
import com.boeing.msgdiscovery.backend.dto.QueryDtos.QueryRequest;
import com.boeing.msgdiscovery.backend.dto.QueryDtos.QueryResponse;
import com.boeing.msgdiscovery.backend.service.QueryService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** Read-only query endpoints. */
@RestController
@RequestMapping("/api/query")
@RequiredArgsConstructor
@Slf4j
@Tag(name = "Query", description = "Curated and ad-hoc Cypher over the discovery graph")
public class QueryController {

    private final QueryService queryService;

    @Operation(
        summary = "List the curated queries",
        description = """
            The questions people actually ask, grouped by category:

            - **INVENTORY** - what systems are here, who defines them, who uses them
            - **WRAPPERS** - the in-house layer, its blast radius, and where it leaks
            - **DESTINATIONS** - queues and topics, and which modules share them
            - **MIGRATION** - legacy footprint, hardcoded endpoints, multi-system files
            - **EVIDENCE** - the audit trail behind every finding

            Each entry includes its Cypher, so the list doubles as a worked tutorial.
            """)
    @GetMapping("/precanned")
    public ResponseEntity<List<PreCannedQuery>> preCanned() {
        return ResponseEntity.ok(queryService.getPreCannedQueries());
    }

    @Operation(
        summary = "Run a curated query",
        description = """
            Runs one query by id. Notable ones:

            - `systems-overview` - the whole estate at a glance
            - `hidden-dependencies` - files that depend on a broker without naming it
            - `leaky-abstractions` - files that bypass their own wrapper
            - `legacy-jbossmq` - everything still tied to the legacy stack
            - `hardcoded-endpoints` - broker URLs written into source or config
            """)
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Results",
            content = @Content(schema = @Schema(implementation = QueryResponse.class))),
        @ApiResponse(responseCode = "404", description = "No such query id")
    })
    @GetMapping("/precanned/{queryId}")
    public ResponseEntity<QueryResponse> runPreCanned(
            @Parameter(description = "Query id", example = "hidden-dependencies")
            @PathVariable("queryId") String queryId) {

        if (queryService.findById(queryId).isEmpty()) {
            return ResponseEntity.status(404)
                .body(QueryResponse.failure("Unknown query id: " + queryId));
        }
        return ResponseEntity.ok(queryService.executePreCanned(queryId));
    }

    @Operation(
        summary = "Run ad-hoc Cypher",
        description = """
            Executes your own query, read-only.

            **Schema**
            ```
            (:Project)-[:CONTAINS]->(:File)
            (:File)-[:DEFINES {confidence, evidenceCount, topEvidence}]->(:MessagingSystem)
            (:File)-[:USES    {confidence, evidenceCount, viaWrapper}]->(:MessagingSystem)
            (:File)-[:DECLARES]->(:Wrapper)-[:WRAPS]->(:MessagingSystem)
            (:File)-[:USES_WRAPPER {callCount, firstLine}]->(:Wrapper)
            (:File)-[:REFERENCES {refCount, firstLine}]->(:Destination)-[:ON]->(:MessagingSystem)
            (:File)-[:HAS_EVIDENCE]->(:Evidence)-[:ABOUT]->(:MessagingSystem)
            ```

            System ids: `ACTIVEMQ`, `KAFKA`, `JBOSSMQ`, `RABBITMQ`, `IBMMQ`,
            `JMS_GENERIC`, `HOME_GROWN`.

            **Examples**
            ```cypher
            // Everything touching ActiveMQ, directly or otherwise
            MATCH (f:File)-[r:USES|DEFINES]->(:MessagingSystem {id:'ACTIVEMQ'})
            RETURN f.path, type(r), r.confidence ORDER BY r.confidence DESC

            // The wrapper with the widest reach
            MATCH (f:File)-[:USES_WRAPPER]->(w:Wrapper)
            RETURN w.simpleName, count(f) AS dependents ORDER BY dependents DESC LIMIT 5

            // Queues named in more than one module
            MATCH (f:File)-[:REFERENCES]->(d:Destination)
            WITH d, collect(DISTINCT f.module) AS modules
            WHERE size(modules) > 1 RETURN d.name, modules
            ```

            Writes are rejected, and the session itself is read-only.
            Results are capped at 2,000 rows.
            """)
    @PostMapping("/execute")
    public ResponseEntity<QueryResponse> execute(
            @io.swagger.v3.oas.annotations.parameters.RequestBody(
                required = true,
                content = @Content(examples = {
                    @ExampleObject(name = "Files using ActiveMQ",
                        value = "{\"cypher\": \"MATCH (f:File)-[:USES]->(:MessagingSystem {id:'ACTIVEMQ'}) "
                            + "RETURN f.path AS filePath, f.module AS module LIMIT 25\"}"),
                    @ExampleObject(name = "Wrapper fan-out",
                        value = "{\"cypher\": \"MATCH (f:File)-[:USES_WRAPPER]->(w:Wrapper) "
                            + "RETURN w.simpleName AS wrapper, count(f) AS dependents "
                            + "ORDER BY dependents DESC\"}")
                }))
            @Valid @RequestBody QueryRequest request) {

        QueryResponse response = queryService.execute(request);
        return response.success()
            ? ResponseEntity.ok(response)
            : ResponseEntity.badRequest().body(response);
    }
}
