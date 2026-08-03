package com.boeing.msgdiscovery.backend.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;

import java.time.LocalDateTime;

/**
 * One frame of live scan progress, delivered over Server-Sent Events.
 *
 * <p>A scan of a large monorepo takes minutes, and the phase matters as much as the
 * percentage: users who see "resolving wrapper usage" understand why the file counter has
 * stopped moving, whereas a frozen progress bar reads as a hang.
 */
@Builder
@Schema(description = "Scan progress frame streamed over SSE")
public record ScanProgressEvent(

    @Schema(description = "PARSING_JAVA, SCANNING_CONFIG, SCANNING_BUILD, " +
                          "DETECTING_WRAPPERS, RESOLVING_WRAPPER_USAGE, WRITING_GRAPH, " +
                          "COMPLETE or ERROR")
    String phase,

    @Schema(description = "File currently being processed")
    String fileName,

    @Schema(description = "Full path of that file")
    String filePath,

    @Schema(description = "1-based index of the current file")
    int fileIndex,

    @Schema(description = "Total files to process")
    int totalFiles,

    @Schema(description = "Files that produced findings so far")
    int filesWithFindings,

    @Schema(description = "Observations recorded so far")
    int evidenceFound,

    @Schema(description = "In-house wrappers found so far")
    int wrappersFound,

    @Schema(description = "Populated on the terminal COMPLETE frame")
    ScanResponse result,

    @Schema(description = "Populated on an ERROR frame")
    String error,

    LocalDateTime timestamp
) {}
