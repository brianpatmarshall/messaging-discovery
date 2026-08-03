package com.boeing.msgdiscovery.scanner;

import com.boeing.msgdiscovery.model.MessagingSystem;
import com.boeing.msgdiscovery.model.UsageRole;

/**
 * The conclusion drawn from a pile of evidence: this file, this system, this role,
 * this much confidence.
 *
 * <p>One link becomes one {@code DEFINES} or {@code USES} relationship in Neo4J. The
 * individual observations behind it stay in the graph as {@code (:Evidence)} nodes, but
 * the link is what queries traverse - so it carries everything a query needs to filter on
 * without walking down to the evidence.
 *
 * @param filePath      the file
 * @param system        the messaging system
 * @param role          defines it, or merely uses it
 * @param confidence    0-100, from the weights of the distinct evidence kinds behind it
 * @param evidenceCount how many separate observations support this link
 * @param viaWrapper    true when the file only reaches this system through an in-house
 *                      wrapper - the flag that separates "would need rewriting" from
 *                      "would not notice a broker swap"
 * @param topEvidence   the strongest single observation, for display in a table row
 */
public record SystemLink(
    String filePath,
    MessagingSystem system,
    UsageRole role,
    int confidence,
    int evidenceCount,
    boolean viaWrapper,
    String topEvidence
) {
}
