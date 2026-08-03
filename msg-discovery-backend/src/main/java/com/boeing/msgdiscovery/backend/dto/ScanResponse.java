package com.boeing.msgdiscovery.backend.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;

import java.time.LocalDateTime;
import java.util.List;

/**
 * What a scan found, summarised.
 *
 * <p>Detail stays in the graph - this is the panel the UI shows when the scan finishes,
 * so it carries counts and the per-system breakdown rather than thousands of findings.
 */
@Builder
@Schema(description = "Summary of a completed scan")
public record ScanResponse(

    @Schema(description = "Whether the scan completed", example = "true")
    boolean success,

    @Schema(description = "Status or error message")
    String message,

    @Schema(description = "Path that was scanned", example = "/src/my-app")
    String projectPath,

    @Schema(description = "Project name, taken from the root directory", example = "my-app")
    String projectName,

    @Schema(description = "When the scan ran")
    LocalDateTime scannedAt,

    @Schema(description = "How long the scan took", example = "4821")
    long durationMillis,

    @Schema(description = ".java files walked", example = "12043")
    int javaFilesScanned,

    @Schema(description = ".properties/.yml/.xml files walked", example = "310")
    int configFilesScanned,

    @Schema(description = "pom.xml/build.gradle files walked", example = "48")
    int buildFilesScanned,

    @Schema(description = "Files that produced at least one finding", example = "287")
    int filesWithFindings,

    @Schema(description = "Individual observations recorded", example = "3914")
    int evidenceCount,

    @Schema(description = "DEFINES/USES relationships written", example = "612")
    int linkCount,

    @Schema(description = "In-house messaging abstractions found", example = "9")
    int wrapperCount,

    @Schema(description = "Call sites reaching into those wrappers", example = "204")
    int wrapperUsageCount,

    @Schema(description = "Distinct queue/topic names found", example = "73")
    int destinationCount,

    @Schema(description = "Per-system breakdown")
    List<SystemBreakdown> systems
) {

    /**
     * One system's footprint in this scan.
     *
     * @param system        enum id, e.g. {@code ACTIVEMQ}
     * @param displayName   human label, e.g. {@code ActiveMQ}
     * @param colorKey      palette slot, so server and UI agree on colours
     * @param definingFiles files that stand the system up
     * @param usingFiles    files that consume it
     * @param viaWrapperFiles subset of usingFiles that only reach it through a wrapper -
     *                      the number that tells you how much a broker swap would really cost
     */
    @Builder
    @Schema(description = "One messaging system's footprint")
    public record SystemBreakdown(
        String system,
        String displayName,
        String colorKey,
        int definingFiles,
        int usingFiles,
        int viaWrapperFiles
    ) {}
}
