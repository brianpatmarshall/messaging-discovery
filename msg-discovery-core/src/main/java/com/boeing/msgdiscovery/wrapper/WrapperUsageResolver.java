package com.boeing.msgdiscovery.wrapper;

import com.boeing.msgdiscovery.model.WrapperType;
import com.boeing.msgdiscovery.model.WrapperUsage;
import com.boeing.msgdiscovery.parser.FileAnalysis;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Second pass: find every file that calls into a home-grown wrapper.
 *
 * <p>Runs entirely off the name index the first pass already built, so no file is parsed
 * twice. On a large monorepo that difference is minutes.
 *
 * <h2>Resolving a bare name</h2>
 * Java lets you write {@code MessageBus} without a package, so the same simple name can
 * refer to different wrappers in different files. Resolution follows the language's own
 * rules, in order: an exact import wins, then a wildcard import of the declaring package,
 * then same-package visibility. Only when no wrapper anywhere else shares the name do we
 * accept an unexplained reference - and when two candidates remain genuinely ambiguous we
 * record nothing, because a wrong edge here would misattribute an entire subsystem.
 */
public class WrapperUsageResolver {

    private static final Logger log = LoggerFactory.getLogger(WrapperUsageResolver.class);

    /**
     * @param wrappers the wrappers discovered by {@link WrapperDetector}
     * @param analyses first-pass results for every Java file in the project
     */
    public List<WrapperUsage> resolve(List<WrapperType> wrappers, List<FileAnalysis> analyses) {
        if (wrappers.isEmpty()) {
            return List.of();
        }

        Map<String, WrapperType> byFqn = new LinkedHashMap<>();
        Map<String, List<WrapperType>> bySimpleName = new HashMap<>();
        for (WrapperType wrapper : wrappers) {
            byFqn.put(wrapper.fqn(), wrapper);
            bySimpleName.computeIfAbsent(wrapper.simpleName(), k -> new ArrayList<>()).add(wrapper);
        }

        List<WrapperUsage> usages = new ArrayList<>();

        for (FileAnalysis analysis : analyses) {
            if (!analysis.parsed()) {
                continue;
            }

            // Referenced by simple name somewhere in the body.
            for (Map.Entry<String, List<FileAnalysis.NameRef>> entry : analysis.typeRefs().entrySet()) {
                List<WrapperType> candidates = bySimpleName.get(entry.getKey());
                if (candidates == null) {
                    continue;
                }
                WrapperType wrapper = disambiguate(candidates, analysis);
                if (wrapper == null || wrapper.filePath().equals(analysis.filePath())) {
                    continue;   // unresolvable, or the wrapper's own declaration
                }
                for (FileAnalysis.NameRef ref : entry.getValue()) {
                    usages.add(new WrapperUsage(wrapper.fqn(), wrapper.simpleName(),
                        analysis.filePath(), ref.enclosingClass(), ref.lineNumber(), ref.snippet()));
                }
            }

            // Imported but never referenced by simple name in a position we index
            // (static-only use, annotations, reflection). The import alone is proof enough.
            for (String imported : analysis.importedFqns()) {
                WrapperType wrapper = byFqn.get(imported);
                if (wrapper == null
                    || wrapper.filePath().equals(analysis.filePath())
                    || analysis.typeRefs().containsKey(wrapper.simpleName())) {
                    continue;
                }
                usages.add(new WrapperUsage(wrapper.fqn(), wrapper.simpleName(),
                    analysis.filePath(), analysis.primaryType(), 0, "import " + imported));
            }
        }

        log.info("Wrapper usage: {} call sites across the project", usages.size());
        return usages;
    }

    /**
     * Apply Java's own name resolution order. Returns null rather than guessing when two
     * wrappers remain equally plausible.
     */
    private WrapperType disambiguate(List<WrapperType> candidates, FileAnalysis analysis) {
        // A globally unique simple name cannot refer to anything else, so accept it
        // without demanding an import - nested types and same-file references would
        // otherwise be lost.
        if (candidates.size() == 1) {
            return candidates.get(0);
        }

        // Exact import wins outright.
        for (WrapperType candidate : candidates) {
            if (analysis.importedFqns().contains(candidate.fqn())) {
                return candidate;
            }
        }
        // Then a wildcard import of the declaring package.
        for (WrapperType candidate : candidates) {
            if (analysis.importedFqns().contains(packageOf(candidate.fqn()))) {
                return candidate;
            }
        }
        // Then same-package visibility.
        List<WrapperType> samePackage = candidates.stream()
            .filter(candidate -> packageOf(candidate.fqn()).equals(analysis.packageName()))
            .toList();
        if (samePackage.size() == 1) {
            return samePackage.get(0);
        }
        return null;
    }

    private String packageOf(String fqn) {
        int lastDot = fqn.lastIndexOf('.');
        return lastDot >= 0 ? fqn.substring(0, lastDot) : "";
    }
}
