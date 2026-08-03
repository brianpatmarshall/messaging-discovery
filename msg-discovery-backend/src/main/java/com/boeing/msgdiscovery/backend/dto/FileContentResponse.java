package com.boeing.msgdiscovery.backend.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;

import java.util.List;

/**
 * A source file, plus the lines within it the scanner flagged.
 *
 * <p>Returning the highlight lines with the content is what makes the viewer useful: a
 * 900-line class opens scrolled to the three lines that actually mention a broker, instead
 * of leaving the reader to search for them.
 */
@Builder
@Schema(description = "File contents with the lines that produced findings")
public record FileContentResponse(

    String path,
    String fileName,
    String content,
    int lineCount,

    @Schema(description = "1-based line numbers carrying evidence")
    List<Integer> highlightLines,

    @Schema(description = "What was found, line by line")
    List<Finding> findings
) {

    @Builder
    @Schema(description = "One finding in this file")
    public record Finding(
        int lineNumber,
        String system,
        String role,
        String kind,
        String detail
    ) {}
}
