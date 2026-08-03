package com.boeing.msgdiscovery.signature;

import com.boeing.msgdiscovery.model.MessagingSystem;
import com.boeing.msgdiscovery.model.UsageRole;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Everything we know about how one messaging system looks in source code.
 *
 * <p>Signatures are data, not code. Adding support for Solace or Pulsar should mean adding
 * one entry to {@link SignatureRegistry} - never touching a visitor. That constraint is
 * what keeps the AST detector small enough to reason about.
 *
 * @param system                the system this signature identifies
 * @param importPrefixes        package prefixes; the highest-signal, lowest-noise matcher
 * @param types                 simple type names distinctive enough to attribute on sight
 * @param importOnlyTypes       simple names too generic to trust ({@code Connection},
 *                              {@code Queue}, {@code Message}) - attributed only when an
 *                              import proves where they came from
 * @param definingTypes         subset of the above whose construction or declaration means
 *                              this file <em>stands the system up</em> rather than merely
 *                              consuming it
 * @param annotations           simple annotation names mapped to the role they imply
 * @param literalPatterns       broker URLs and ports as they appear in string literals
 * @param configKeyFragments    lowercase substrings matched against config file keys
 * @param buildArtifactFragments lowercase substrings matched against Maven/Gradle coordinates
 * @param apiMethods            method names characteristic of the API, used as weak
 *                              corroboration once a file is already implicated
 */
public record MessagingSignature(
    MessagingSystem system,
    List<String> importPrefixes,
    Set<String> types,
    Set<String> importOnlyTypes,
    Set<String> definingTypes,
    Map<String, UsageRole> annotations,
    List<Pattern> literalPatterns,
    List<String> configKeyFragments,
    List<String> buildArtifactFragments,
    Set<String> apiMethods
) {

    /** True when {@code importName} falls under any of this signature's package prefixes. */
    public boolean matchesImport(String importName) {
        return importPrefixes.stream().anyMatch(importName::startsWith);
    }

    /**
     * True when a bare simple name is distinctive enough to attribute without an import.
     * {@code ActiveMQConnectionFactory} qualifies; {@code Session} very much does not.
     */
    public boolean matchesType(String simpleName) {
        return types.contains(simpleName);
    }

    /** True when the name is one this system claims, but only with import corroboration. */
    public boolean matchesImportOnlyType(String simpleName) {
        return importOnlyTypes.contains(simpleName);
    }

    /** True when naming or constructing this type means the file defines the system. */
    public boolean isDefiningType(String simpleName) {
        return definingTypes.contains(simpleName);
    }

    /** The role implied by an annotation, or null when this system does not claim it. */
    public UsageRole annotationRole(String annotationName) {
        return annotations.get(annotationName);
    }

    /** The first broker-URL pattern this literal matches, or null. */
    public String matchLiteral(String literal) {
        for (Pattern pattern : literalPatterns) {
            if (pattern.matcher(literal).find()) {
                return pattern.pattern();
            }
        }
        return null;
    }

    /** The first config-key fragment contained in {@code key}, or null. Key must be lowercase. */
    public String matchConfigKey(String lowercaseKey) {
        for (String fragment : configKeyFragments) {
            if (lowercaseKey.contains(fragment)) {
                return fragment;
            }
        }
        return null;
    }

    /** The first build-coordinate fragment contained in {@code coordinate}, or null. */
    public String matchBuildArtifact(String lowercaseCoordinate) {
        for (String fragment : buildArtifactFragments) {
            if (lowercaseCoordinate.contains(fragment)) {
                return fragment;
            }
        }
        return null;
    }
}
