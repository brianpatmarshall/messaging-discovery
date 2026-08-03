package com.boeing.msgdiscovery.backend.service;

import com.boeing.msgdiscovery.backend.dto.ScanProgressEvent;
import com.boeing.msgdiscovery.backend.dto.ScanRequest;
import com.boeing.msgdiscovery.backend.dto.ScanResponse;
import com.boeing.msgdiscovery.model.MessagingSystem;
import com.boeing.msgdiscovery.model.UsageRole;
import com.boeing.msgdiscovery.scanner.MessagingScanner;
import com.boeing.msgdiscovery.scanner.ScanResult;
import com.boeing.msgdiscovery.scanner.SystemLink;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Runs scans and writes them to the graph.
 *
 * <p>Two phases with different characteristics: the walk is CPU-bound (AST parsing across
 * thousands of files) while the write is IO-bound (batched Cypher). Keeping them separate
 * is what lets progress reporting say something honest about which one you are waiting on.
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class ScanService {

    private final GraphPopulatorService graphPopulator;
    private final ObjectMapper objectMapper;

    private final MessagingScanner scanner = new MessagingScanner();

    /** Synchronous scan. Fine for small projects; use the SSE endpoint for large ones. */
    public ScanResponse scan(ScanRequest request) {
        Path projectPath = validate(request.projectPath());

        try {
            if (request.shouldClearFirst()) {
                graphPopulator.clearProject(projectPath.toString());
            }
            ScanResult result = scanner.scan(projectPath);
            graphPopulator.populate(result);
            return toResponse(result, true, "Scan completed successfully");
        } catch (IOException e) {
            log.error("Scan of {} failed", projectPath, e);
            return ScanResponse.builder()
                .success(false)
                .projectPath(projectPath.toString())
                .message("Scan failed: " + e.getMessage())
                .build();
        }
    }

    /**
     * Scan with live progress over SSE.
     *
     * <p>Runs on a worker thread so events can stream while the walk proceeds. Progress
     * frames are throttled: a scan touching 40,000 files would otherwise emit 40,000
     * events, which costs more in serialisation and browser re-renders than the scan
     * itself costs in parsing.
     */
    @Async
    public void scanWithProgress(ScanRequest request, SseEmitter emitter) {
        Path projectPath;
        try {
            projectPath = validate(request.projectPath());
        } catch (IllegalArgumentException e) {
            sendError(emitter, e.getMessage());
            return;
        }

        try {
            if (request.shouldClearFirst()) {
                send(emitter, "progress", ScanProgressEvent.builder()
                    .phase("CLEARING")
                    .fileName("Removing previous results for this path")
                    .timestamp(LocalDateTime.now())
                    .build());
                graphPopulator.clearProject(projectPath.toString());
            }

            AtomicLong lastEmit = new AtomicLong();
            MessagingScanner.ScanProgressListener listener =
                (phase, fileName, filePath, index, total, withFindings, evidence, wrappers) -> {
                    long now = System.currentTimeMillis();
                    boolean isMilestone = index == total || filePath.isEmpty();
                    // ~12 frames a second is smooth to the eye and cheap to produce.
                    if (!isMilestone && now - lastEmit.get() < 80) {
                        return;
                    }
                    lastEmit.set(now);
                    send(emitter, "progress", ScanProgressEvent.builder()
                        .phase(phase)
                        .fileName(fileName)
                        .filePath(filePath)
                        .fileIndex(index)
                        .totalFiles(total)
                        .filesWithFindings(withFindings)
                        .evidenceFound(evidence)
                        .wrappersFound(wrappers)
                        .timestamp(LocalDateTime.now())
                        .build());
                };

            ScanResult result = scanner.scan(projectPath, listener);

            send(emitter, "progress", ScanProgressEvent.builder()
                .phase("WRITING_GRAPH")
                .fileName("Writing " + result.stats().evidenceCount() + " findings to Neo4J")
                .fileIndex(result.stats().filesWithFindings())
                .totalFiles(result.stats().filesWithFindings())
                .filesWithFindings(result.stats().filesWithFindings())
                .evidenceFound(result.stats().evidenceCount())
                .wrappersFound(result.stats().wrapperCount())
                .timestamp(LocalDateTime.now())
                .build());

            graphPopulator.populate(result);

            send(emitter, "complete", ScanProgressEvent.builder()
                .phase("COMPLETE")
                .fileName("Scan complete")
                .fileIndex(result.stats().filesWithFindings())
                .totalFiles(result.stats().filesWithFindings())
                .filesWithFindings(result.stats().filesWithFindings())
                .evidenceFound(result.stats().evidenceCount())
                .wrappersFound(result.stats().wrapperCount())
                .result(toResponse(result, true, "Scan completed successfully"))
                .timestamp(LocalDateTime.now())
                .build());
            emitter.complete();

        } catch (Exception e) {
            log.error("Streaming scan of {} failed", projectPath, e);
            sendError(emitter, e.getMessage() == null ? e.toString() : e.getMessage());
        }
    }

    // ------------------------------------------------------------------

    private Path validate(String rawPath) {
        if (rawPath == null || rawPath.isBlank()) {
            throw new IllegalArgumentException("projectPath is required");
        }
        Path path = Paths.get(rawPath).toAbsolutePath().normalize();
        if (!Files.exists(path)) {
            throw new IllegalArgumentException("Path does not exist: " + path
                + " (inside Docker this must be a container path such as /src/my-app)");
        }
        if (!Files.isDirectory(path)) {
            throw new IllegalArgumentException("Path is not a directory: " + path);
        }
        return path;
    }

    /** Roll the scan up into the summary panel the UI shows when it finishes. */
    private ScanResponse toResponse(ScanResult result, boolean success, String message) {
        ScanResult.ScanStats stats = result.stats();

        record Counts(Set<String> defining, Set<String> using, Set<String> viaWrapper) {}
        Map<MessagingSystem, Counts> perSystem = new LinkedHashMap<>();

        for (SystemLink link : result.links()) {
            Counts counts = perSystem.computeIfAbsent(link.system(),
                s -> new Counts(new LinkedHashSet<>(), new LinkedHashSet<>(), new LinkedHashSet<>()));
            if (link.role() == UsageRole.DEFINES) {
                counts.defining().add(link.filePath());
            } else {
                counts.using().add(link.filePath());
                if (link.viaWrapper()) {
                    counts.viaWrapper().add(link.filePath());
                }
            }
        }

        List<ScanResponse.SystemBreakdown> breakdown = new ArrayList<>();
        // Iterate the enum rather than the map so ordering is stable across scans.
        for (MessagingSystem system : MessagingSystem.values()) {
            Counts counts = perSystem.get(system);
            if (counts == null) {
                continue;
            }
            breakdown.add(ScanResponse.SystemBreakdown.builder()
                .system(system.name())
                .displayName(system.displayName())
                .colorKey(system.colorKey())
                .definingFiles(counts.defining().size())
                .usingFiles(counts.using().size())
                .viaWrapperFiles(counts.viaWrapper().size())
                .build());
        }

        return ScanResponse.builder()
            .success(success)
            .message(message)
            .projectPath(result.projectPath())
            .projectName(result.projectName())
            .scannedAt(LocalDateTime.now())
            .durationMillis(stats.durationMillis())
            .javaFilesScanned(stats.javaFilesScanned())
            .configFilesScanned(stats.configFilesScanned())
            .buildFilesScanned(stats.buildFilesScanned())
            .filesWithFindings(stats.filesWithFindings())
            .evidenceCount(stats.evidenceCount())
            .linkCount(stats.linkCount())
            .wrapperCount(stats.wrapperCount())
            .wrapperUsageCount(stats.wrapperUsageCount())
            .destinationCount(stats.destinationCount())
            .systems(breakdown)
            .build();
    }

    private void send(SseEmitter emitter, String eventName, ScanProgressEvent event) {
        try {
            emitter.send(SseEmitter.event()
                .name(eventName)
                .data(objectMapper.writeValueAsString(event)));
        } catch (Exception e) {
            // The browser closed the tab or navigated away. Not an error worth surfacing.
            log.debug("Could not send SSE frame: {}", e.getMessage());
        }
    }

    private void sendError(SseEmitter emitter, String message) {
        send(emitter, "error", ScanProgressEvent.builder()
            .phase("ERROR")
            .error(message)
            .timestamp(LocalDateTime.now())
            .build());
        emitter.complete();
    }
}
