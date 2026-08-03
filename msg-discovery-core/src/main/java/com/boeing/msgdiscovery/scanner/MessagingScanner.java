package com.boeing.msgdiscovery.scanner;

import com.boeing.msgdiscovery.model.DestinationRef;
import com.boeing.msgdiscovery.model.EvidenceKind;
import com.boeing.msgdiscovery.model.MessagingEvidence;
import com.boeing.msgdiscovery.model.MessagingSystem;
import com.boeing.msgdiscovery.model.ScannedFile;
import com.boeing.msgdiscovery.model.UsageRole;
import com.boeing.msgdiscovery.model.WrapperType;
import com.boeing.msgdiscovery.model.WrapperUsage;
import com.boeing.msgdiscovery.parser.BuildFileScanner;
import com.boeing.msgdiscovery.parser.ConfigFileScanner;
import com.boeing.msgdiscovery.parser.FileAnalysis;
import com.boeing.msgdiscovery.parser.MessagingJavaParser;
import com.boeing.msgdiscovery.wrapper.WrapperDetector;
import com.boeing.msgdiscovery.wrapper.WrapperUsageResolver;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Walks a project and produces the complete messaging picture.
 *
 * <h2>Why two passes</h2>
 * The first pass parses every Java file and records what it sees. Only when that is done
 * do we know which in-house types are messaging wrappers - a wrapper is defined partly by
 * what it contains, so it cannot be recognised until its own file has been read. The
 * second pass then attributes wrapper call sites, and it costs nothing extra because the
 * first pass already indexed every name each file references. No file is read twice.
 *
 * <p>The payoff is the transitive edge. A file that calls {@code MessageBus.publish()} and
 * never mentions a vendor gets a {@code USES ActiveMQ} relationship tagged
 * {@code viaWrapper}, which is what turns a twelve-file grep result into the four hundred
 * files a migration actually has to plan around.
 */
public class MessagingScanner {

    private static final Logger log = LoggerFactory.getLogger(MessagingScanner.class);

    /** Build output and tooling directories - never source, always large. */
    private static final Set<String> EXCLUDED_DIRS = Set.of(
        "target", "build", "out", "bin", "dist", "node_modules",
        ".git", ".svn", ".hg", ".idea", ".gradle", ".mvn", ".settings",
        "coverage", "generated-sources", "generated-test-sources"
    );

    private static final Set<String> CONFIG_EXTENSIONS = Set.of(
        ".properties", ".yml", ".yaml", ".xml", ".cfg", ".conf"
    );

    /** Reported alongside file counts so a slow scan is explicable. */
    public interface ScanProgressListener {
        void onProgress(String phase, String fileName, String filePath,
                        int fileIndex, int totalFiles,
                        int filesWithFindings, int evidenceFound, int wrappersFound);
    }

    private final MessagingJavaParser javaParser = new MessagingJavaParser();
    private final ConfigFileScanner configScanner = new ConfigFileScanner();
    private final BuildFileScanner buildScanner = new BuildFileScanner();
    private final WrapperDetector wrapperDetector = new WrapperDetector();
    private final WrapperUsageResolver wrapperUsageResolver = new WrapperUsageResolver();

    public ScanResult scan(Path projectRoot) throws IOException {
        return scan(projectRoot, null);
    }

    public ScanResult scan(Path projectRoot, ScanProgressListener listener) throws IOException {
        long started = System.currentTimeMillis();
        log.info("Scanning {} for messaging systems", projectRoot);

        Inventory inventory = walk(projectRoot);
        int totalFiles = inventory.total();
        log.info("Found {} java, {} config, {} build files",
            inventory.javaFiles.size(), inventory.configFiles.size(), inventory.buildFiles.size());

        List<MessagingEvidence> evidence = new ArrayList<>();
        List<DestinationRef> destinations = new ArrayList<>();   // reassigned after wrapper resolution
        List<FileAnalysis> analyses = new ArrayList<>();
        Map<String, ScannedFile> filesWithFindings = new LinkedHashMap<>();

        int index = 0;

        // ---- Pass 1a: Java sources -------------------------------------
        for (Path javaFile : inventory.javaFiles) {
            index++;
            FileAnalysis analysis = javaParser.analyze(javaFile);
            analyses.add(analysis);

            if (!analysis.isEmpty()) {
                evidence.addAll(analysis.evidence());
                destinations.addAll(analysis.destinations());
                filesWithFindings.put(analysis.filePath(), new ScannedFile(
                    analysis.filePath(), javaFile.getFileName().toString(), "JAVA",
                    analysis.fqn(), analysis.packageName(),
                    inventory.moduleOf(analysis.filePath())));
            }

            report(listener, "PARSING_JAVA", javaFile, index, totalFiles,
                filesWithFindings.size(), evidence.size(), 0);
        }

        // ---- Pass 1b: configuration -------------------------------------
        for (Path configFile : inventory.configFiles) {
            index++;
            List<MessagingEvidence> found = configScanner.scan(configFile);
            if (!found.isEmpty()) {
                evidence.addAll(found);
                filesWithFindings.put(configFile.toString(),
                    ScannedFile.fromPath(configFile.toString(), inventory.moduleOf(configFile.toString())));
            }
            report(listener, "SCANNING_CONFIG", configFile, index, totalFiles,
                filesWithFindings.size(), evidence.size(), 0);
        }

        // ---- Pass 1c: build files ---------------------------------------
        for (Path buildFile : inventory.buildFiles) {
            index++;
            List<MessagingEvidence> found = buildScanner.scan(buildFile);
            if (!found.isEmpty()) {
                evidence.addAll(found);
                filesWithFindings.put(buildFile.toString(),
                    ScannedFile.fromPath(buildFile.toString(), inventory.moduleOf(buildFile.toString())));
            }
            report(listener, "SCANNING_BUILD", buildFile, index, totalFiles,
                filesWithFindings.size(), evidence.size(), 0);
        }

        // ---- Pass 2: wrappers and their call sites -----------------------
        List<WrapperType> wrappers = wrapperDetector.detect(analyses);
        report(listener, "DETECTING_WRAPPERS", null, index, totalFiles,
            filesWithFindings.size(), evidence.size(), wrappers.size());

        List<WrapperUsage> wrapperUsages = wrapperUsageResolver.resolve(wrappers, analyses);
        report(listener, "RESOLVING_WRAPPER_USAGE", null, index, totalFiles,
            filesWithFindings.size(), evidence.size(), wrappers.size());

        // Wrapper declarations and call sites are themselves evidence, and both pull
        // files into the graph that direct detection would have missed entirely.
        evidence.addAll(wrapperDeclarationEvidence(wrappers, filesWithFindings, inventory, analyses));
        evidence.addAll(wrapperUsageEvidence(wrappers, wrapperUsages, filesWithFindings, inventory));

        // ---- Conclusions --------------------------------------------------
        List<SystemLink> links = buildLinks(evidence, wrappers, wrapperUsages);
        destinations = attributeOrphanDestinations(destinations, links);

        Set<MessagingSystem> systemsFound = EnumSet.noneOf(MessagingSystem.class);
        evidence.forEach(e -> systemsFound.add(e.system()));

        List<ScannedFile> files = new ArrayList<>(filesWithFindings.values());
        files.sort(Comparator.comparing(ScannedFile::path));

        long elapsed = System.currentTimeMillis() - started;
        ScanResult.ScanStats stats = new ScanResult.ScanStats(
            inventory.javaFiles.size(), inventory.configFiles.size(), inventory.buildFiles.size(),
            files.size(), evidence.size(), links.size(), wrappers.size(),
            wrapperUsages.size(), countDistinctDestinations(destinations), elapsed);

        log.info("Scan complete in {} ms: {} systems, {} files with findings, {} wrappers, {} destinations",
            elapsed, systemsFound.size(), files.size(), wrappers.size(), stats.destinationCount());

        return new ScanResult(
            projectRoot.toString(), projectRoot.getFileName() == null
                ? projectRoot.toString() : projectRoot.getFileName().toString(),
            files, evidence, links, wrappers, wrapperUsages, destinations,
            systemsFound, stats);
    }

    // ------------------------------------------------------------------
    // Walking
    // ------------------------------------------------------------------

    /** Files to visit, plus the module roots used to attribute each one. */
    private static final class Inventory {
        final List<Path> javaFiles = new ArrayList<>();
        final List<Path> configFiles = new ArrayList<>();
        final List<Path> buildFiles = new ArrayList<>();
        /** Sorted longest-first so the nearest enclosing module wins. */
        final TreeSet<String> moduleRoots = new TreeSet<>(
            Comparator.comparingInt(String::length).reversed().thenComparing(Comparator.naturalOrder()));

        int total() {
            return javaFiles.size() + configFiles.size() + buildFiles.size();
        }

        /** Nearest ancestor directory that holds a build file, or "" when there is none. */
        String moduleOf(String filePath) {
            String normalized = filePath.replace('\\', '/');
            for (String root : moduleRoots) {
                if (normalized.startsWith(root + "/")) {
                    int slash = root.lastIndexOf('/');
                    return slash >= 0 ? root.substring(slash + 1) : root;
                }
            }
            return "";
        }
    }

    private Inventory walk(Path projectRoot) throws IOException {
        Inventory inventory = new Inventory();

        Files.walkFileTree(projectRoot, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                String name = dir.getFileName() == null ? "" : dir.getFileName().toString();
                if (EXCLUDED_DIRS.contains(name)) {
                    return FileVisitResult.SKIP_SUBTREE;
                }
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                String fileName = file.getFileName().toString();
                String lower = fileName.toLowerCase();

                if (lower.endsWith(".java")) {
                    inventory.javaFiles.add(file);
                } else if (BuildFileScanner.isBuildFile(fileName)) {
                    inventory.buildFiles.add(file);
                    Path parent = file.getParent();
                    if (parent != null) {
                        inventory.moduleRoots.add(parent.toString().replace('\\', '/'));
                    }
                } else if (isConfigFile(lower)) {
                    inventory.configFiles.add(file);
                }
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFileFailed(Path file, IOException exc) {
                log.debug("Could not access {}", file);
                return FileVisitResult.CONTINUE;
            }
        });

        return inventory;
    }

    private boolean isConfigFile(String lowercaseName) {
        return CONFIG_EXTENSIONS.stream().anyMatch(lowercaseName::endsWith);
    }

    // ------------------------------------------------------------------
    // Wrapper-derived evidence
    // ------------------------------------------------------------------

    /**
     * A wrapper's declaring file defines the systems it wraps, and defines the
     * Home-Grown "system" itself. Without this the wrapper's own file could look like a
     * mere consumer of JMS rather than the estate's messaging front door.
     */
    private List<MessagingEvidence> wrapperDeclarationEvidence(
            List<WrapperType> wrappers,
            Map<String, ScannedFile> filesWithFindings,
            Inventory inventory,
            List<FileAnalysis> analyses) {

        Map<String, FileAnalysis> byPath = new HashMap<>();
        analyses.forEach(a -> byPath.put(a.filePath(), a));

        List<MessagingEvidence> evidence = new ArrayList<>();
        for (WrapperType wrapper : wrappers) {
            evidence.add(MessagingEvidence.of(wrapper.filePath(), wrapper.simpleName(),
                MessagingSystem.HOME_GROWN, UsageRole.DEFINES, EvidenceKind.TYPE_REFERENCE,
                wrapper.kind() + " " + wrapper.simpleName(),
                "In-house " + wrapper.kind().name().toLowerCase().replace('_', ' ')
                    + " over " + describe(wrapper.systems()), 0));

            for (MessagingSystem system : wrapper.systems()) {
                if (system == MessagingSystem.HOME_GROWN) {
                    continue;
                }
                evidence.add(MessagingEvidence.of(wrapper.filePath(), wrapper.simpleName(),
                    system, UsageRole.DEFINES, EvidenceKind.TYPE_REFERENCE,
                    wrapper.simpleName() + " wraps " + system.displayName(),
                    wrapper.simpleName() + " exposes " + describe(wrapper.apiMethods())
                        + " over " + system.displayName(), 0));
            }

            filesWithFindings.computeIfAbsent(wrapper.filePath(), path -> {
                FileAnalysis analysis = byPath.get(path);
                return analysis == null
                    ? ScannedFile.fromPath(path, inventory.moduleOf(path))
                    : new ScannedFile(path, fileNameOf(path), "JAVA",
                        analysis.fqn(), analysis.packageName(), inventory.moduleOf(path));
            });
        }
        return evidence;
    }

    /**
     * Every call into a wrapper is a use of whatever that wrapper wraps. This is the edge
     * that makes the tool worth running: these files never name a vendor, so nothing else
     * would connect them to the broker they depend on.
     */
    private List<MessagingEvidence> wrapperUsageEvidence(
            List<WrapperType> wrappers,
            List<WrapperUsage> usages,
            Map<String, ScannedFile> filesWithFindings,
            Inventory inventory) {

        Map<String, WrapperType> byFqn = new HashMap<>();
        wrappers.forEach(w -> byFqn.put(w.fqn(), w));

        List<MessagingEvidence> evidence = new ArrayList<>();
        for (WrapperUsage usage : usages) {
            WrapperType wrapper = byFqn.get(usage.wrapperFqn());
            if (wrapper == null) {
                continue;
            }

            evidence.add(MessagingEvidence.of(usage.filePath(), usage.className(),
                MessagingSystem.HOME_GROWN, UsageRole.USES, EvidenceKind.VIA_WRAPPER,
                usage.wrapperSimpleName(), usage.snippet(), usage.lineNumber()));

            for (MessagingSystem system : wrapper.systems()) {
                if (system == MessagingSystem.HOME_GROWN) {
                    continue;
                }
                evidence.add(MessagingEvidence.of(usage.filePath(), usage.className(),
                    system, UsageRole.USES, EvidenceKind.VIA_WRAPPER,
                    "via " + usage.wrapperSimpleName(), usage.snippet(), usage.lineNumber()));
            }

            filesWithFindings.computeIfAbsent(usage.filePath(),
                path -> ScannedFile.fromPath(path, inventory.moduleOf(path)));
        }
        return evidence;
    }

    // ------------------------------------------------------------------
    // Turning evidence into conclusions
    // ------------------------------------------------------------------

    /**
     * Collapse evidence into one link per (file, system, role).
     *
     * <p>Confidence counts each <em>kind</em> of evidence once. Twenty {@code send()} calls
     * are one fact about a file, not twenty; an import plus a construction plus a broker
     * URL is three independent facts and should score far higher. Repetition still adds a
     * small capped bonus, because a file with forty Kafka calls really is more entangled
     * than one with a single call.
     */
    private List<SystemLink> buildLinks(List<MessagingEvidence> evidence,
                                        List<WrapperType> wrappers,
                                        List<WrapperUsage> wrapperUsages) {

        record Key(String filePath, MessagingSystem system, UsageRole role) {}

        Map<Key, List<MessagingEvidence>> grouped = new LinkedHashMap<>();
        for (MessagingEvidence e : evidence) {
            grouped.computeIfAbsent(new Key(e.filePath(), e.system(), e.role()),
                k -> new ArrayList<>()).add(e);
        }

        List<SystemLink> links = new ArrayList<>(grouped.size());
        for (Map.Entry<Key, List<MessagingEvidence>> entry : grouped.entrySet()) {
            List<MessagingEvidence> group = entry.getValue();

            Set<EvidenceKind> kinds = EnumSet.noneOf(EvidenceKind.class);
            group.forEach(e -> kinds.add(e.kind()));

            int base = kinds.stream().mapToInt(EvidenceKind::weight).sum();
            int repetitionBonus = Math.min(20, group.size() - kinds.size());
            int confidence = Math.min(100, base + repetitionBonus);

            // "Only through a wrapper" means literally that: no direct evidence at all.
            boolean viaWrapper = kinds.size() == 1 && kinds.contains(EvidenceKind.VIA_WRAPPER);

            MessagingEvidence strongest = group.stream()
                .max(Comparator.comparingInt(e -> e.kind().weight()))
                .orElse(group.get(0));

            links.add(new SystemLink(
                entry.getKey().filePath(), entry.getKey().system(), entry.getKey().role(),
                confidence, group.size(), viaWrapper,
                strongest.kind().displayName() + ": " + strongest.detail()));
        }

        log.debug("Derived {} links from {} pieces of evidence ({} wrappers, {} wrapper usages)",
            links.size(), evidence.size(), wrappers.size(), wrapperUsages.size());
        return links;
    }

    /**
     * Attach a system to destinations that had none at parse time.
     *
     * <p>These come from files with no vendor evidence of their own - a service that calls
     * {@code messageBus.publish("ORDER.SUBMIT.Q", ...)} and nothing else. Until wrapper
     * resolution has run there is no way to know which broker that queue lives on, and
     * dropping them would lose exactly the destinations a wrapped estate cares about most:
     * the ones application teams actually name.
     *
     * <p>A destination whose file still has no link after all of that really is
     * unattributable - a string that merely looked like a queue name - and is discarded.
     */
    private List<DestinationRef> attributeOrphanDestinations(List<DestinationRef> destinations,
                                                             List<SystemLink> links) {
        Map<String, MessagingSystem> dominantByFile = new HashMap<>();
        Map<String, Integer> bestConfidence = new HashMap<>();
        for (SystemLink link : links) {
            // Home-Grown is a routing hop, not an answer to "which broker is this queue on".
            if (link.system() == MessagingSystem.HOME_GROWN) {
                continue;
            }
            int current = bestConfidence.getOrDefault(link.filePath(), -1);
            if (link.confidence() > current) {
                bestConfidence.put(link.filePath(), link.confidence());
                dominantByFile.put(link.filePath(), link.system());
            }
        }

        List<DestinationRef> attributed = new ArrayList<>(destinations.size());
        int dropped = 0;
        for (DestinationRef ref : destinations) {
            if (ref.system() != null) {
                attributed.add(ref);
                continue;
            }
            MessagingSystem system = dominantByFile.get(ref.filePath());
            if (system == null) {
                dropped++;
                continue;
            }
            attributed.add(new DestinationRef(ref.name(), ref.kind(), system, ref.filePath(),
                ref.className(), ref.lineNumber(), ref.snippet()));
        }

        if (dropped > 0) {
            log.debug("Discarded {} destination-shaped strings from files with no messaging link", dropped);
        }
        return attributed;
    }

    // ------------------------------------------------------------------
    // Small helpers
    // ------------------------------------------------------------------

    private int countDistinctDestinations(List<DestinationRef> destinations) {
        Set<String> names = new LinkedHashSet<>();
        destinations.forEach(d -> names.add(d.name() + "|" + d.system()));
        return names.size();
    }

    private void report(ScanProgressListener listener, String phase, Path file,
                        int index, int total, int filesWithFindings, int evidenceCount, int wrappers) {
        if (listener == null) {
            return;
        }
        String name = file == null ? phase : file.getFileName().toString();
        String path = file == null ? "" : file.toString();
        listener.onProgress(phase, name, path, index, total, filesWithFindings, evidenceCount, wrappers);
    }

    private static String describe(Set<?> values) {
        if (values.isEmpty()) {
            return "none";
        }
        return String.join(", ", values.stream().map(Object::toString).sorted().toList());
    }

    private static String fileNameOf(String path) {
        String normalized = path.replace('\\', '/');
        int slash = normalized.lastIndexOf('/');
        return slash >= 0 ? normalized.substring(slash + 1) : normalized;
    }
}
