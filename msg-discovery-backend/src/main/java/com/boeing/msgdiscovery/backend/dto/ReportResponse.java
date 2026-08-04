package com.boeing.msgdiscovery.backend.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;

import java.time.LocalDateTime;
import java.util.List;

/**
 * A developer-facing report on the messaging estate.
 *
 * <p>Organised around the question a developer actually arrives with: <em>"I have been
 * handed this codebase — what messaging does it use, where is it wired up, and which files
 * will I have to touch?"</em>
 *
 * <p>Every file entry carries the things needed to act on it without opening the graph:
 * the module it belongs to, the line numbers that triggered the finding, the source text
 * behind them, whether the dependency is direct or insulated behind an in-house wrapper,
 * and the queues or topics it names. A report that only said "OrderService uses ActiveMQ"
 * would send the reader straight back to the tool to ask why.
 */
@Builder
@Schema(description = "Developer report on messaging definitions and usage")
public record ReportResponse(

    @Schema(description = "When this report was generated")
    LocalDateTime generatedAt,

    @Schema(description = "Projects included, by scanned root path")
    List<ProjectInfo> projects,

    @Schema(description = "Headline counts")
    Summary summary,

    @Schema(description = "One section per messaging system, with defining and using files")
    List<SystemReport> systems,

    @Schema(description = "In-house abstractions and everything that depends on them")
    List<WrapperReport> wrappers,

    @Schema(description = "Broker URLs and host:port pairs written into source or config")
    List<EndpointFinding> hardcodedEndpoints,

    @Schema(description = "Files touching more than one messaging system")
    List<HotspotFile> multiSystemFiles,

    @Schema(description = "Files that use a wrapper and also bypass it to the vendor API")
    List<LeakFinding> leakyAbstractions
) {

    @Builder
    @Schema(description = "A scanned project")
    public record ProjectInfo(String name, String rootPath, String scannedAt, long filesWithFindings) {}

    @Builder
    @Schema(description = "Headline counts for the report")
    public record Summary(
        int systemsCovered,
        int definingFiles,
        int usingFiles,
        int viaWrapperFiles,
        int wrappers,
        int destinations,
        int modules,
        int hardcodedEndpoints,
        int multiSystemFiles,
        int leakyAbstractions
    ) {}

    /**
     * One messaging system's section.
     *
     * @param definingFiles files that stand the system up — the ones a migration rewrites
     * @param usingFiles    files that consume it — mostly left alone, unless they bypass
     *                      the wrapper
     */
    @Builder
    @Schema(description = "One messaging system's section of the report")
    public record SystemReport(
        String system,
        String displayName,
        String vendor,
        String category,
        String colorKey,
        String description,
        int definingCount,
        int usingCount,
        int viaWrapperCount,
        List<FileEntry> definingFiles,
        List<FileEntry> usingFiles,
        List<DestinationEntry> destinations
    ) {}

    /**
     * A file's relationship to one messaging system.
     *
     * @param access      "direct" or "via wrapper" — the single most useful field here,
     *                    because it decides whether a broker change touches this file
     * @param viaWrappers the in-house types this file goes through, when access is indirect
     * @param evidence    why the tool believes this, with line numbers to jump to
     */
    @Builder
    @Schema(description = "A file and why it appears in this section")
    public record FileEntry(
        String path,
        String fileName,
        String module,
        String fqn,
        String packageName,
        String fileType,
        int confidence,
        String access,
        List<String> viaWrappers,
        String topEvidence,
        List<EvidenceEntry> evidence,
        List<String> destinations
    ) {}

    @Builder
    @Schema(description = "One observation supporting a finding")
    public record EvidenceEntry(
        String kind,
        String role,
        String detail,
        int line,
        String snippet
    ) {}

    @Builder
    @Schema(description = "A queue or topic and how widely it is referenced")
    public record DestinationEntry(
        String name,
        String kind,
        int referencedByFiles,
        List<String> modules
    ) {}

    @Builder
    @Schema(description = "An in-house messaging abstraction and its blast radius")
    public record WrapperReport(
        String fqn,
        String simpleName,
        String kind,
        String path,
        String module,
        int confidence,
        List<String> wraps,
        List<String> apiMethods,
        int dependentCount,
        List<DependentFile> dependents
    ) {}

    @Builder
    @Schema(description = "A file that calls into a wrapper")
    public record DependentFile(String path, String fileName, String module, int callCount, int firstLine) {}

    @Builder
    @Schema(description = "A broker endpoint hardcoded in source or config")
    public record EndpointFinding(
        String system,
        String endpoint,
        String fileName,
        String fileType,
        String module,
        int line,
        String path
    ) {}

    @Builder
    @Schema(description = "A file touching several messaging systems")
    public record HotspotFile(String path, String fileName, String module, List<String> systems) {}

    @Builder
    @Schema(description = "A file that bypasses its own wrapper")
    public record LeakFinding(
        String path,
        String fileName,
        String module,
        String system,
        String wrapper,
        String directUsage
    ) {}
}
