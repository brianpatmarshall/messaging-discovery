package com.boeing.msgdiscovery.backend.controller;

import com.boeing.msgdiscovery.backend.dto.FileContentResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.neo4j.driver.AccessMode;
import org.neo4j.driver.Driver;
import org.neo4j.driver.Session;
import org.neo4j.driver.SessionConfig;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Serves source files so a finding can be read in context.
 *
 * <p>Findings come back with the lines that produced them, so a 900-line class opens
 * scrolled to the three lines that actually mention a broker rather than leaving the
 * reader to hunt.
 *
 * <h2>Path safety</h2>
 * This endpoint turns a user-supplied string into a filesystem read, so it is the one
 * place in the application where getting it wrong hands out {@code /etc/shadow}. Two
 * checks, in this order: normalise the path first, then require it to sit under a
 * configured root. Normalising first matters - {@code /src/../etc/passwd} passes a naive
 * prefix test but resolves to {@code /etc/passwd}, and only normalising before comparing
 * catches it.
 */
@RestController
@RequestMapping("/api/files")
@RequiredArgsConstructor
@Slf4j
@Tag(name = "Files", description = "Read source files with their findings highlighted")
public class FileController {

    private final Driver driver;

    /**
     * Directories readable through this endpoint. Defaults suit the Docker layout, where
     * the host's source tree is mounted at {@code /src}. Override with
     * {@code files.allowed-roots} to scan from elsewhere.
     */
    @Value("${files.allowed-roots:/src,/srv,/projects,/workspace}")
    private String[] allowedRoots;

    @Operation(
        summary = "Read a file with its findings",
        description = "Returns the file's contents plus the line numbers that produced "
            + "findings, so the viewer can highlight them. The path must sit under one of "
            + "the configured allowed roots.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "File contents"),
        @ApiResponse(responseCode = "400", description = "Path outside the allowed roots"),
        @ApiResponse(responseCode = "404", description = "No such file")
    })
    @GetMapping("/content")
    public ResponseEntity<?> content(
            @Parameter(description = "Absolute path to the file", required = true,
                       example = "/src/my-app/src/main/java/com/acme/MessageBus.java")
            @RequestParam("path") String requestedPath) {

        if (requestedPath == null || requestedPath.isBlank()) {
            return ResponseEntity.badRequest().body(Map.of("error", "path is required"));
        }

        // Normalise BEFORE the prefix check - see the class comment.
        Path path = Paths.get(requestedPath).toAbsolutePath().normalize();

        if (!isUnderAllowedRoot(path)) {
            log.warn("Blocked read outside allowed roots: {}", requestedPath);
            return ResponseEntity.badRequest().body(Map.of(
                "error", "Path is outside the allowed roots",
                "allowedRoots", List.of(allowedRoots)));
        }

        if (!Files.isRegularFile(path)) {
            return ResponseEntity.status(404).body(Map.of("error", "File not found: " + path));
        }

        try {
            String content = Files.readString(path);
            List<FileContentResponse.Finding> findings = findingsFor(requestedPath);

            Set<Integer> highlights = new LinkedHashSet<>();
            findings.stream()
                .map(FileContentResponse.Finding::lineNumber)
                .filter(line -> line > 0)
                .forEach(highlights::add);

            return ResponseEntity.ok(FileContentResponse.builder()
                .path(requestedPath)
                .fileName(path.getFileName().toString())
                .content(content)
                .lineCount((int) content.lines().count())
                .highlightLines(new ArrayList<>(highlights))
                .findings(findings)
                .build());

        } catch (IOException e) {
            log.error("Could not read {}", path, e);
            return ResponseEntity.internalServerError()
                .body(Map.of("error", "Could not read file: " + e.getMessage()));
        }
    }

    /**
     * Looks findings up by the path as recorded in the graph, which is the string the
     * caller passed in - the normalised form may differ (symlinks, trailing slashes) and
     * would miss.
     */
    private List<FileContentResponse.Finding> findingsFor(String filePath) {
        List<FileContentResponse.Finding> findings = new ArrayList<>();
        try (Session session = driver.session(
                SessionConfig.builder().withDefaultAccessMode(AccessMode.READ).build())) {

            session.run("""
                MATCH (f:File {path: $path})-[:HAS_EVIDENCE]->(e:Evidence)
                RETURN e.lineNumber AS line, e.system AS system, e.role AS role,
                       e.kindLabel AS kind, e.detail AS detail
                ORDER BY e.lineNumber
                """, Map.of("path", filePath))
                .forEachRemaining(record -> findings.add(FileContentResponse.Finding.builder()
                    .lineNumber(record.get("line").asInt(0))
                    .system(record.get("system").asString(""))
                    .role(record.get("role").asString(""))
                    .kind(record.get("kind").asString(""))
                    .detail(record.get("detail").asString(""))
                    .build()));

        } catch (Exception e) {
            // The file is still worth showing even if the graph lookup fails.
            log.debug("Could not load findings for {}: {}", filePath, e.getMessage());
        }
        return findings;
    }

    private boolean isUnderAllowedRoot(Path path) {
        for (String root : allowedRoots) {
            if (root == null || root.isBlank()) {
                continue;
            }
            Path allowed = Paths.get(root.trim()).toAbsolutePath().normalize();
            if (path.startsWith(allowed)) {
                return true;
            }
        }
        return false;
    }
}
