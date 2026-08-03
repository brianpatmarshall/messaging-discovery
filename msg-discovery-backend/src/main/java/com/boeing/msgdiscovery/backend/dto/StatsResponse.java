package com.boeing.msgdiscovery.backend.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;

import java.util.List;

/**
 * The dashboard payload: one request, everything above the fold.
 *
 * <p>Deliberately one endpoint rather than six. The dashboard would otherwise fire a
 * handful of parallel requests that each open a Neo4J session, and the panels would pop in
 * at different moments - which looks broken even when it is fast.
 */
@Builder
@Schema(description = "Aggregate view of the discovery graph")
public record StatsResponse(

    @Schema(description = "Projects scanned", example = "3")
    long projectCount,

    @Schema(description = "Files with at least one finding", example = "287")
    long fileCount,

    @Schema(description = "Messaging systems actually present", example = "4")
    long systemCount,

    @Schema(description = "In-house wrappers found", example = "9")
    long wrapperCount,

    @Schema(description = "Distinct queues and topics", example = "73")
    long destinationCount,

    @Schema(description = "Individual observations recorded", example = "3914")
    long evidenceCount,

    @Schema(description = "Per-system rollup, strongest footprint first")
    List<SystemStat> systems,

    @Schema(description = "Files touching the most systems - the migration hot spots")
    List<HotspotStat> hotspots,

    @Schema(description = "Wrappers ranked by how many files depend on them")
    List<WrapperStat> topWrappers,

    @Schema(description = "How findings were proven, by evidence kind")
    List<EvidenceStat> evidenceBreakdown,

    @Schema(description = "Per-module system spread")
    List<ModuleStat> modules
) {

    /**
     * @param viaWrapperFiles files that reach this system only through an in-house wrapper.
     *                        The gap between this and {@code usingFiles} is the number of
     *                        files a broker migration would have to touch by hand.
     */
    @Builder
    @Schema(description = "One system's footprint")
    public record SystemStat(
        String system,
        String displayName,
        String vendor,
        String category,
        String colorKey,
        String description,
        long definingFiles,
        long usingFiles,
        long viaWrapperFiles,
        long destinations,
        long wrappers
    ) {}

    /** A file entangled with more than one messaging system. */
    @Builder
    @Schema(description = "A file touching multiple systems")
    public record HotspotStat(
        String path,
        String fileName,
        String module,
        long systemCount,
        List<String> systems
    ) {}

    /** A wrapper and its blast radius. */
    @Builder
    @Schema(description = "An in-house wrapper and how far it reaches")
    public record WrapperStat(
        String fqn,
        String simpleName,
        String kind,
        String path,
        long dependentFiles,
        List<String> wraps
    ) {}

    /** How many findings each kind of proof accounts for. */
    @Builder
    @Schema(description = "Evidence kind distribution")
    public record EvidenceStat(String kind, long count) {}

    /** Systems per build module. */
    @Builder
    @Schema(description = "A module and the systems it touches")
    public record ModuleStat(String module, long fileCount, List<String> systems) {}
}
