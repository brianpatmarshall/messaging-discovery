package com.boeing.msgdiscovery.backend.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;

import java.util.List;

/**
 * A force-directed view of the estate: systems, wrappers and modules as nodes, with the
 * dependency edges between them.
 *
 * <p>Modules stand in for files here. A real estate has hundreds of files touching
 * messaging and a node-link diagram of those is an unreadable hairball; rolled up to the
 * module, the same data becomes the picture people actually want - which parts of the
 * system talk to which broker, and what sits in between.
 */
@Builder
@Schema(description = "Graph view of systems, wrappers and modules")
public record TopologyResponse(

    @Schema(description = "Nodes in the diagram")
    List<TopologyNode> nodes,

    @Schema(description = "Directed edges between them")
    List<TopologyEdge> edges
) {

    /**
     * @param id     unique within the response
     * @param type   SYSTEM, WRAPPER or MODULE - drives shape and colour
     * @param weight relative size, e.g. dependent file count
     */
    @Builder
    @Schema(description = "A topology node")
    public record TopologyNode(
        String id,
        String label,
        String type,
        String colorKey,
        long weight,
        String detail
    ) {}

    /**
     * @param kind DEFINES, USES, VIA_WRAPPER or WRAPS
     * @param weight how many files back this edge, used for line thickness
     */
    @Builder
    @Schema(description = "A topology edge")
    public record TopologyEdge(
        String source,
        String target,
        String kind,
        long weight
    ) {}
}
