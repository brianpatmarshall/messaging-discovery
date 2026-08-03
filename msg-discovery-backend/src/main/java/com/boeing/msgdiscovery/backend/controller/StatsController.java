package com.boeing.msgdiscovery.backend.controller;

import com.boeing.msgdiscovery.backend.dto.StatsResponse;
import com.boeing.msgdiscovery.backend.dto.TopologyResponse;
import com.boeing.msgdiscovery.backend.service.StatsService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** Dashboard and topology endpoints. */
@RestController
@RequestMapping("/api/stats")
@RequiredArgsConstructor
@Tag(name = "Statistics", description = "Dashboard rollups and the topology view")
public class StatsController {

    private final StatsService statsService;

    @Operation(
        summary = "Dashboard data",
        description = """
            Everything above the fold in one request: totals, the per-system rollup,
            multi-system hotspot files, the widest-reaching wrappers, the evidence-kind
            breakdown, and per-module spread.

            Systems with no findings are included with zero counts - "no RabbitMQ anywhere"
            is a conclusion, not a gap in the data.
            """)
    @GetMapping
    public ResponseEntity<StatsResponse> stats() {
        return ResponseEntity.ok(statsService.getStats());
    }

    @Operation(
        summary = "Topology graph",
        description = """
            Nodes and edges for the force-directed view: messaging systems, in-house
            wrappers, and build modules.

            Rolled up to the module rather than the file, because a node-link diagram of
            several hundred files is unreadable while the same data at module granularity
            shows exactly which parts of the estate depend on which broker.
            """)
    @GetMapping("/topology")
    public ResponseEntity<TopologyResponse> topology() {
        return ResponseEntity.ok(statsService.getTopology());
    }

    @Operation(
        summary = "Health check",
        description = "Neo4J connectivity and current file count. Drives the header status "
            + "light and the container healthcheck.")
    @GetMapping("/health")
    public ResponseEntity<Map<String, Object>> health() {
        Map<String, Object> health = statsService.health();
        return "healthy".equals(health.get("status"))
            ? ResponseEntity.ok(health)
            : ResponseEntity.internalServerError().body(health);
    }
}
