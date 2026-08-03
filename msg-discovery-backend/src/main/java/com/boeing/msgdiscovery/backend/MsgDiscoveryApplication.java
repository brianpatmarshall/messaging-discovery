package com.boeing.msgdiscovery.backend;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableAsync;

/**
 * Entry point for the Messaging Discovery backend.
 *
 * <p>Four API surfaces:
 * <ul>
 *   <li>{@code /api/scan} - walk a codebase and populate the graph, with SSE progress</li>
 *   <li>{@code /api/query} - pre-canned and ad-hoc Cypher against the discovery graph</li>
 *   <li>{@code /api/systems} - per-system rollups and the topology view</li>
 *   <li>{@code /api/files} - read a source file so findings can be shown in context</li>
 * </ul>
 *
 * <p>{@code @EnableAsync} exists for the SSE scan endpoint: the scan runs on a worker
 * thread so progress events can stream while the walk is still in progress.
 */
@SpringBootApplication
@EnableAsync
public class MsgDiscoveryApplication {

    public static void main(String[] args) {
        SpringApplication.run(MsgDiscoveryApplication.class, args);
    }
}
