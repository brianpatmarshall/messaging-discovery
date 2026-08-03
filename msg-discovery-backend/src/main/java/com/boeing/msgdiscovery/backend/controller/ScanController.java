package com.boeing.msgdiscovery.backend.controller;

import com.boeing.msgdiscovery.backend.dto.ScanRequest;
import com.boeing.msgdiscovery.backend.dto.ScanResponse;
import com.boeing.msgdiscovery.backend.service.GraphPopulatorService;
import com.boeing.msgdiscovery.backend.service.ScanService;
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
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.Map;

/** Scanning endpoints. */
@RestController
@RequestMapping("/api/scan")
@RequiredArgsConstructor
@Slf4j
@Tag(name = "Scan", description = "Walk a codebase and populate the discovery graph")
public class ScanController {

    /** An hour. A first scan of a large monorepo genuinely can take tens of minutes. */
    private static final long SSE_TIMEOUT_MILLIS = 3_600_000L;

    private final ScanService scanService;
    private final GraphPopulatorService graphPopulator;

    @Operation(
        summary = "Scan a codebase",
        description = """
            Walks a project and records which messaging systems it uses.

            **What gets scanned**
            - `.java` - imports, type references, annotations, broker URLs, listener methods
            - `.properties` / `.yml` / `.xml` - broker URLs, JNDI providers, bootstrap servers
            - `pom.xml` / `build.gradle` - messaging client dependencies

            **Two passes.** The first reads every file. The second identifies in-house
            wrapper classes and attributes their call sites, so a file that only calls
            `MessageBus.publish()` still ends up linked to the ActiveMQ underneath it.

            **Re-scanning is safe.** By default previous results for the same path are
            removed first, so the graph reflects the code as it is now.

            Skipped directories: `target/`, `build/`, `node_modules/`, `.git/`, `.gradle/`.
            """)
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Scan completed",
            content = @Content(mediaType = "application/json",
                schema = @Schema(implementation = ScanResponse.class))),
        @ApiResponse(responseCode = "400", description = "Path missing, non-existent, or not a directory")
    })
    @PostMapping
    public ResponseEntity<ScanResponse> scan(
            @io.swagger.v3.oas.annotations.parameters.RequestBody(
                required = true,
                content = @Content(examples = @ExampleObject(
                    value = "{\"projectPath\": \"/src/my-app\", \"clearFirst\": true}")))
            @Valid @RequestBody ScanRequest request) {

        log.info("Scan requested for {}", request.projectPath());
        try {
            ScanResponse response = scanService.scan(request);
            return response.success()
                ? ResponseEntity.ok(response)
                : ResponseEntity.badRequest().body(response);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(ScanResponse.builder()
                .success(false).message(e.getMessage()).build());
        } catch (Exception e) {
            log.error("Scan failed", e);
            return ResponseEntity.internalServerError().body(ScanResponse.builder()
                .success(false).message("Internal error: " + e.getMessage()).build());
        }
    }

    @Operation(
        summary = "Scan with live progress (SSE)",
        description = """
            Same scan, streamed. Connect with an `EventSource` and listen for:

            - `progress` - a frame per phase/file, throttled to roughly 12 per second
            - `complete` - carries the full `ScanResponse` in its `result` field
            - `error` - carries a message in its `error` field

            Progress frames are throttled deliberately: an unthrottled scan of a large
            monorepo would emit tens of thousands of events, which costs more than the
            parsing does.
            """)
    @GetMapping(value = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter stream(
            @Parameter(description = "Absolute path to the project root", example = "/src/my-app")
            @RequestParam("projectPath") String projectPath,

            @Parameter(description = "Remove previous results for this path first")
            @RequestParam(name = "clearFirst", defaultValue = "true") boolean clearFirst) {

        log.info("Streaming scan requested for {}", projectPath);
        SseEmitter emitter = new SseEmitter(SSE_TIMEOUT_MILLIS);
        scanService.scanWithProgress(new ScanRequest(projectPath, clearFirst), emitter);
        return emitter;
    }

    @Operation(
        summary = "Delete a project's results",
        description = "Removes every file, finding, wrapper and evidence node written by "
            + "scans of this path. The MessagingSystem nodes remain.")
    @DeleteMapping
    public ResponseEntity<Map<String, Object>> clear(
            @Parameter(description = "Project root path to clear", example = "/src/my-app")
            @RequestParam("projectPath") String projectPath) {

        graphPopulator.clearProject(projectPath);
        return ResponseEntity.ok(Map.of("cleared", projectPath));
    }

    @Operation(
        summary = "Reset the whole graph",
        description = "Removes every project, file, wrapper, destination and evidence node, "
            + "then re-seeds the messaging system catalogue. Use when starting a fresh audit.")
    @DeleteMapping("/all")
    public ResponseEntity<Map<String, Object>> clearAll() {
        graphPopulator.clearAll();
        return ResponseEntity.ok(Map.of("cleared", "all"));
    }
}
