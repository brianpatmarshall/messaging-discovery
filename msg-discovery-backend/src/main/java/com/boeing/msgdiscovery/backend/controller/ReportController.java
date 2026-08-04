package com.boeing.msgdiscovery.backend.controller;

import com.boeing.msgdiscovery.backend.dto.ReportResponse;
import com.boeing.msgdiscovery.backend.service.ReportMarkdownWriter;
import com.boeing.msgdiscovery.backend.service.ReportService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.format.DateTimeFormatter;
import java.util.List;

/** Report generation. */
@RestController
@RequestMapping("/api/report")
@RequiredArgsConstructor
@Slf4j
@Tag(name = "Report", description = "Developer report on messaging definitions and usage")
public class ReportController {

    private final ReportService reportService;
    private final ReportMarkdownWriter markdownWriter;

    @Operation(
        summary = "Generate the report as JSON",
        description = """
            Builds a developer report: for every messaging system, the files that **define**
            it (connection factories, broker URLs, listener config) and the files that
            **use** it, plus the in-house wrappers in between.

            Each file entry carries what a developer needs to act without re-opening the
            tool: module, fully qualified name, whether access is direct or via a wrapper,
            the queues and topics it names, and the line numbers behind each finding.

            **Parameters**
            - `systems` — restrict to specific systems, e.g. `KAFKA,ACTIVEMQ,HOME_GROWN`.
              Omit for everything found.
            - `minConfidence` — drop weaker findings. 45 is the tool's own
              "worth a human glance" threshold.
            - `includeEvidence` — set false for a shorter summary with no per-line detail.
            """)
    @ApiResponses(@ApiResponse(responseCode = "200", description = "The report",
        content = @Content(schema = @Schema(implementation = ReportResponse.class))))
    @GetMapping
    public ResponseEntity<ReportResponse> report(
            @Parameter(description = "Comma-separated system ids", example = "KAFKA,ACTIVEMQ,HOME_GROWN")
            @RequestParam(name = "systems", required = false) List<String> systems,

            @Parameter(description = "Minimum confidence (0-100)", example = "0")
            @RequestParam(name = "minConfidence", defaultValue = "0") int minConfidence,

            @Parameter(description = "Include per-line evidence")
            @RequestParam(name = "includeEvidence", defaultValue = "true") boolean includeEvidence) {

        return ResponseEntity.ok(reportService.generate(systems, minConfidence, includeEvidence));
    }

    @Operation(
        summary = "Generate the report as Markdown",
        description = """
            The same report rendered as Markdown, served as a download.

            Markdown because that is where these end up — a pull request description, a
            wiki page, a migration ticket. Per-file evidence is folded into `<details>`
            blocks so the document stays readable while the line numbers remain one click
            away. GitHub, GitLab and Confluence all render this.
            """)
    @GetMapping(value = "/markdown", produces = "text/markdown")
    public ResponseEntity<String> markdown(
            @RequestParam(name = "systems", required = false) List<String> systems,
            @RequestParam(name = "minConfidence", defaultValue = "0") int minConfidence,
            @RequestParam(name = "includeEvidence", defaultValue = "true") boolean includeEvidence,

            @Parameter(description = "Serve as a file download rather than inline text")
            @RequestParam(name = "download", defaultValue = "true") boolean download) {

        ReportResponse report = reportService.generate(systems, minConfidence, includeEvidence);
        String markdown = markdownWriter.write(report);

        String filename = "messaging-report-"
            + report.generatedAt().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmm"))
            + ".md";

        ResponseEntity.BodyBuilder response = ResponseEntity.ok()
            .contentType(MediaType.parseMediaType("text/markdown; charset=UTF-8"));

        if (download) {
            response.header(HttpHeaders.CONTENT_DISPOSITION,
                "attachment; filename=\"" + filename + "\"");
        }

        return response.body(markdown);
    }
}
