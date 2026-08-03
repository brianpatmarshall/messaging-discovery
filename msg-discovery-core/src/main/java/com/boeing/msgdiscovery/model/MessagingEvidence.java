package com.boeing.msgdiscovery.model;

/**
 * One concrete observation: "in this file, at this line, this text proves this system is
 * being defined or used".
 *
 * <p>Evidence is the atom of the whole system. The scanner emits thousands of these; the
 * graph populator groups them into {@code DEFINES}/{@code USES} relationships and keeps
 * the individual observations as {@code (:Evidence)} nodes so a reviewer can always ask
 * "why do you think that?" and get a file, a line number and a snippet back.
 *
 * @param filePath   absolute path of the file the observation came from
 * @param className  enclosing type at that point, or the file's primary type
 * @param system     which messaging system this points at
 * @param role       whether this observation argues for DEFINES or USES
 * @param kind       what sort of proof it is, which sets its weight
 * @param detail     the matched token - import name, type name, annotation, config key
 * @param snippet    a trimmed slice of source for display, never more than ~200 chars
 * @param lineNumber 1-based line, or 0 when the source position was unavailable
 */
public record MessagingEvidence(
    String filePath,
    String className,
    MessagingSystem system,
    UsageRole role,
    EvidenceKind kind,
    String detail,
    String snippet,
    int lineNumber
) {

    /** Longest snippet we keep. Anything more is noise in a table cell. */
    private static final int MAX_SNIPPET = 200;

    public MessagingEvidence {
        snippet = trim(snippet);
    }

    private static String trim(String raw) {
        if (raw == null) {
            return "";
        }
        String flattened = raw.replaceAll("\\s+", " ").trim();
        return flattened.length() <= MAX_SNIPPET
            ? flattened
            : flattened.substring(0, MAX_SNIPPET) + "...";
    }

    /**
     * Convenience factory so detectors read as one line per rule rather than an
     * eight-argument constructor call wrapped over four lines.
     */
    public static MessagingEvidence of(String filePath, String className, MessagingSystem system,
                                       UsageRole role, EvidenceKind kind, String detail,
                                       String snippet, int lineNumber) {
        return new MessagingEvidence(filePath, className, system, role, kind, detail, snippet, lineNumber);
    }
}
