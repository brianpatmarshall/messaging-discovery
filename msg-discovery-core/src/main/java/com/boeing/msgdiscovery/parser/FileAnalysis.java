package com.boeing.msgdiscovery.parser;

import com.boeing.msgdiscovery.model.DestinationRef;
import com.boeing.msgdiscovery.model.MessagingEvidence;
import com.boeing.msgdiscovery.model.MessagingSystem;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Everything the first pass learned about one Java file.
 *
 * <p>The scanner makes exactly one parse of each file and reads everything it will ever
 * need out of it here, including the raw type references that the second pass will later
 * need to resolve home-grown wrapper usage. Re-parsing a large monorepo a second time to
 * find wrapper call sites would roughly double scan time for no extra information.
 *
 * @param filePath      absolute path
 * @param fqn           fully qualified name of the primary type, or null if undeterminable
 * @param packageName   declared package, or "" for the default package
 * @param primaryType   simple name of the primary type
 * @param parsed        false when JavaParser could not read the file; the rest is then empty
 * @param importedSystems messaging systems proven present by imports alone
 * @param evidence      findings that survived the corroboration filter
 * @param destinations  queue/topic names referenced here
 * @param types         every type declared in this file, for wrapper candidate scoring
 * @param typeRefs      capitalised names referenced here, with up to a few positions each;
 *                      this is the index the wrapper-usage pass runs against
 * @param importedFqns  every imported fully qualified name, for exact wrapper matching
 */
public record FileAnalysis(
    String filePath,
    String fqn,
    String packageName,
    String primaryType,
    boolean parsed,
    Set<MessagingSystem> importedSystems,
    List<MessagingEvidence> evidence,
    List<DestinationRef> destinations,
    List<TypeCandidate> types,
    Map<String, List<NameRef>> typeRefs,
    Set<String> importedFqns
) {

    /** A single textual reference to a name, kept only so the UI can link to a line. */
    public record NameRef(int lineNumber, String snippet, String enclosingClass) {}

    /** True when this file produced nothing worth putting in the graph. */
    public boolean isEmpty() {
        return evidence.isEmpty() && destinations.isEmpty();
    }
}
