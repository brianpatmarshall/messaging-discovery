package com.boeing.msgdiscovery.model;

/**
 * A call site where some file reaches for an in-house wrapper.
 *
 * <p>Emitted by the scanner's second pass, once the set of wrappers is known. Each one
 * becomes a {@code (:File)-[:USES_WRAPPER]->(:Wrapper)} edge and, transitively, a
 * {@code USES} edge onto whatever the wrapper wraps - tagged {@code viaWrapper} so the
 * "who touches the vendor API directly?" query can exclude it.
 *
 * @param wrapperFqn        fully qualified name of the wrapper being used
 * @param wrapperSimpleName how it was written at the call site
 * @param filePath          the calling file
 * @param className         enclosing type in the calling file
 * @param lineNumber        1-based line of the reference
 * @param snippet           the reference as written, trimmed for display
 */
public record WrapperUsage(
    String wrapperFqn,
    String wrapperSimpleName,
    String filePath,
    String className,
    int lineNumber,
    String snippet
) {
    public WrapperUsage {
        snippet = snippet == null ? "" : snippet.replaceAll("\\s+", " ").trim();
        if (snippet.length() > 200) {
            snippet = snippet.substring(0, 200) + "...";
        }
    }
}
