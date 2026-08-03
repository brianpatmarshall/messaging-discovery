package com.boeing.msgdiscovery.backend.service;

import com.boeing.msgdiscovery.model.DestinationRef;
import com.boeing.msgdiscovery.model.MessagingEvidence;
import com.boeing.msgdiscovery.model.MessagingSystem;
import com.boeing.msgdiscovery.model.ScannedFile;
import com.boeing.msgdiscovery.model.WrapperType;
import com.boeing.msgdiscovery.model.WrapperUsage;
import com.boeing.msgdiscovery.scanner.ScanResult;
import com.boeing.msgdiscovery.scanner.SystemLink;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.neo4j.driver.Driver;
import org.neo4j.driver.Session;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Writes a scan into Neo4J.
 *
 * <h2>The graph</h2>
 * <pre>
 *   (:Project)-[:CONTAINS]-&gt;(:File)
 *
 *   (:File)-[:DEFINES  {confidence, evidenceCount, topEvidence}]-&gt;(:MessagingSystem)
 *   (:File)-[:USES     {confidence, evidenceCount, viaWrapper}  ]-&gt;(:MessagingSystem)
 *
 *   (:File)-[:DECLARES]-&gt;(:Wrapper)-[:WRAPS]-&gt;(:MessagingSystem)
 *   (:File)-[:USES_WRAPPER {callCount, firstLine}]-&gt;(:Wrapper)
 *
 *   (:File)-[:REFERENCES {refCount, firstLine}]-&gt;(:Destination)-[:ON]-&gt;(:MessagingSystem)
 *
 *   (:File)-[:HAS_EVIDENCE]-&gt;(:Evidence)-[:ABOUT]-&gt;(:MessagingSystem)
 * </pre>
 *
 * <p>The shape is chosen so the questions people actually ask are one or two hops. "Which
 * files would a Kafka migration touch?" is a single traversal; "which of those only reach
 * Kafka through our own wrapper, and could therefore be left alone?" is the same traversal
 * with a property filter.
 *
 * <h2>Writes</h2>
 * Everything goes through {@code UNWIND $rows AS r ... MERGE}, in batches. Per-row
 * statements would mean one network round-trip per finding; on a large repository that is
 * the difference between a scan that finishes in seconds and one that appears to hang.
 * Every MERGE key is backed by a uniqueness constraint created in {@code Neo4jConfig}.
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class GraphPopulatorService {

    /** Rows per write transaction. Large enough to amortise round-trips, small enough to stream. */
    private static final int BATCH_SIZE = 1_000;

    /** Files removed per delete transaction, to keep re-scan memory bounded. */
    private static final int DELETE_BATCH_SIZE = 5_000;

    /**
     * Evidence nodes kept per (file, system, role).
     *
     * <p>A file with four hundred {@code send()} calls proves nothing more than one with
     * twenty, but it would write four hundred nodes. The cap keeps the graph proportionate;
     * the true count is preserved on the relationship's {@code evidenceCount} property, and
     * anything dropped is logged rather than silently discarded.
     */
    private static final int MAX_EVIDENCE_PER_LINK = 25;

    private final Driver driver;

    // ------------------------------------------------------------------
    // Public API
    // ------------------------------------------------------------------

    /**
     * Ensure all known systems exist as nodes, even ones this estate does not use.
     *
     * <p>A system with zero files is a real answer - "we found no RabbitMQ anywhere" is
     * worth showing on the dashboard, and it only reads as a finding rather than a gap in
     * the data if the node is present with a count of zero.
     */
    public void seedSystems() {
        List<Map<String, Object>> rows = new ArrayList<>();
        for (MessagingSystem system : MessagingSystem.values()) {
            rows.add(row(
                "id", system.name(),
                "name", system.displayName(),
                "vendor", system.vendor(),
                "category", system.category(),
                "description", system.description(),
                "colorKey", system.colorKey()));
        }

        write("""
            UNWIND $rows AS r
            MERGE (s:MessagingSystem {id: r.id})
            SET s.name        = r.name,
                s.vendor      = r.vendor,
                s.category    = r.category,
                s.description = r.description,
                s.colorKey    = r.colorKey
            """, rows);

        log.debug("Seeded {} messaging system nodes", rows.size());
    }

    /** Write a completed scan. Assumes {@link #clearProject} already ran if requested. */
    public void populate(ScanResult result) {
        long started = System.currentTimeMillis();
        seedSystems();

        writeProject(result);
        writeFiles(result);
        writeLinks(result);
        writeWrappers(result);
        writeWrapperUsages(result);
        writeDestinations(result);
        writeEvidence(result);

        log.info("Graph write for {} finished in {} ms",
            result.projectName(), System.currentTimeMillis() - started);
    }

    /**
     * Remove everything a previous scan of this path wrote.
     *
     * <p>Without this a re-scan would accumulate: files deleted from the codebase would
     * linger in the graph forever, and every query would slowly drift away from the truth.
     * Deletion runs in bounded batches so a large project does not build one enormous
     * transaction.
     */
    public void clearProject(String projectPath) {
        long removed = 0;
        try (Session session = driver.session()) {
            long deleted;
            do {
                deleted = session.executeWrite(tx -> tx.run("""
                    MATCH (p:Project {rootPath: $rootPath})-[:CONTAINS]->(f:File)
                    WITH f LIMIT $limit
                    OPTIONAL MATCH (f)-[:HAS_EVIDENCE]->(e:Evidence)
                    OPTIONAL MATCH (f)-[:DECLARES]->(w:Wrapper)
                    DETACH DELETE e, w, f
                    RETURN count(f) AS deleted
                    """, Map.of("rootPath", projectPath, "limit", DELETE_BATCH_SIZE))
                    .single().get("deleted").asLong());
                removed += deleted;
            } while (deleted > 0);

            // Destinations are shared across files, so they can only go once the last
            // reference to them has been removed.
            session.executeWrite(tx -> tx.run("""
                MATCH (d:Destination)
                WHERE NOT (d)<-[:REFERENCES]-()
                DETACH DELETE d
                """).consume());

            session.executeWrite(tx -> tx.run(
                "MATCH (p:Project {rootPath: $rootPath}) DETACH DELETE p",
                Map.of("rootPath", projectPath)).consume());
        }

        if (removed > 0) {
            log.info("Cleared {} previously scanned files for {}", removed, projectPath);
        }
    }

    /** Wipe the entire graph. Used by the UI's "reset" action. */
    public void clearAll() {
        try (Session session = driver.session()) {
            long deleted;
            do {
                deleted = session.executeWrite(tx -> tx.run("""
                    MATCH (n)
                    WHERE n:File OR n:Evidence OR n:Wrapper OR n:Destination OR n:Project
                    WITH n LIMIT $limit
                    DETACH DELETE n
                    RETURN count(n) AS deleted
                    """, Map.of("limit", DELETE_BATCH_SIZE)).single().get("deleted").asLong());
            } while (deleted > 0);
        }
        seedSystems();
        log.info("Graph cleared");
    }

    // ------------------------------------------------------------------
    // Individual writes
    // ------------------------------------------------------------------

    private void writeProject(ScanResult result) {
        ScanResult.ScanStats stats = result.stats();
        writeSingle("""
            MERGE (p:Project {rootPath: $rootPath})
            SET p.name              = $name,
                p.scannedAt         = datetime(),
                p.javaFilesScanned  = $javaFiles,
                p.filesWithFindings = $filesWithFindings,
                p.wrapperCount      = $wrappers,
                p.destinationCount  = $destinations,
                p.durationMillis    = $duration
            """, row(
                "rootPath", result.projectPath(),
                "name", result.projectName(),
                "javaFiles", stats.javaFilesScanned(),
                "filesWithFindings", stats.filesWithFindings(),
                "wrappers", stats.wrapperCount(),
                "destinations", stats.destinationCount(),
                "duration", stats.durationMillis()));
    }

    private void writeFiles(ScanResult result) {
        List<Map<String, Object>> rows = new ArrayList<>(result.files().size());
        for (ScannedFile file : result.files()) {
            rows.add(row(
                "path", file.path(),
                "fileName", file.fileName(),
                "fileType", file.fileType(),
                "fqn", nullToEmpty(file.fqn()),
                "packageName", nullToEmpty(file.packageName()),
                "module", nullToEmpty(file.module())));
        }

        writeBatched("""
            MATCH (p:Project {rootPath: $rootPath})
            UNWIND $rows AS r
            MERGE (f:File {path: r.path})
            SET f.fileName    = r.fileName,
                f.fileType    = r.fileType,
                f.fqn         = r.fqn,
                f.packageName = r.packageName,
                f.module      = r.module,
                f.project     = $rootPath
            MERGE (p)-[:CONTAINS]->(f)
            """, rows, Map.of("rootPath", result.projectPath()));

        log.debug("Wrote {} file nodes", rows.size());
    }

    /**
     * DEFINES and USES are written by two statements rather than one.
     * Cypher cannot parameterise a relationship type, and the alternative - APOC's
     * {@code apoc.merge.relationship} - would make the plugin a hard requirement for a
     * community-edition deployment. Two statements is the cheaper trade.
     */
    private void writeLinks(ScanResult result) {
        List<Map<String, Object>> defines = new ArrayList<>();
        List<Map<String, Object>> uses = new ArrayList<>();

        for (SystemLink link : result.links()) {
            Map<String, Object> row = row(
                "path", link.filePath(),
                "system", link.system().name(),
                "confidence", link.confidence(),
                "evidenceCount", link.evidenceCount(),
                "viaWrapper", link.viaWrapper(),
                "topEvidence", link.topEvidence());
            switch (link.role()) {
                case DEFINES -> defines.add(row);
                case USES -> uses.add(row);
            }
        }

        writeBatched("""
            UNWIND $rows AS r
            MATCH (f:File {path: r.path})
            MATCH (s:MessagingSystem {id: r.system})
            MERGE (f)-[rel:DEFINES]->(s)
            SET rel.confidence    = r.confidence,
                rel.evidenceCount = r.evidenceCount,
                rel.viaWrapper    = r.viaWrapper,
                rel.topEvidence   = r.topEvidence
            """, defines, Map.of());

        writeBatched("""
            UNWIND $rows AS r
            MATCH (f:File {path: r.path})
            MATCH (s:MessagingSystem {id: r.system})
            MERGE (f)-[rel:USES]->(s)
            SET rel.confidence    = r.confidence,
                rel.evidenceCount = r.evidenceCount,
                rel.viaWrapper    = r.viaWrapper,
                rel.topEvidence   = r.topEvidence
            """, uses, Map.of());

        log.debug("Wrote {} DEFINES and {} USES relationships", defines.size(), uses.size());
    }

    private void writeWrappers(ScanResult result) {
        List<Map<String, Object>> rows = new ArrayList<>(result.wrappers().size());
        for (WrapperType wrapper : result.wrappers()) {
            rows.add(row(
                "fqn", wrapper.fqn(),
                "simpleName", wrapper.simpleName(),
                "path", wrapper.filePath(),
                "kind", wrapper.kind().name(),
                "confidence", wrapper.confidence(),
                "apiMethods", new ArrayList<>(wrapper.apiMethods()),
                "systems", wrapper.systems().stream().map(Enum::name).toList()));
        }

        writeBatched("""
            UNWIND $rows AS r
            MATCH (f:File {path: r.path})
            MERGE (w:Wrapper {fqn: r.fqn})
            SET w.simpleName = r.simpleName,
                w.kind       = r.kind,
                w.confidence = r.confidence,
                w.apiMethods = r.apiMethods,
                w.path       = r.path
            MERGE (f)-[:DECLARES]->(w)
            WITH w, r
            UNWIND r.systems AS systemId
            MATCH (s:MessagingSystem {id: systemId})
            MERGE (w)-[:WRAPS]->(s)
            """, rows, Map.of());

        log.debug("Wrote {} wrapper nodes", rows.size());
    }

    /**
     * One edge per (file, wrapper), carrying the call count - not one edge per call site.
     * A file that calls {@code MessageBus} forty times has one dependency on it, and
     * forty parallel relationships would make every traversal forty times more expensive
     * for no extra information.
     */
    private void writeWrapperUsages(ScanResult result) {
        record Key(String path, String fqn) {}
        Map<Key, List<WrapperUsage>> grouped = new LinkedHashMap<>();
        for (WrapperUsage usage : result.wrapperUsages()) {
            grouped.computeIfAbsent(new Key(usage.filePath(), usage.wrapperFqn()),
                k -> new ArrayList<>()).add(usage);
        }

        List<Map<String, Object>> rows = new ArrayList<>(grouped.size());
        grouped.forEach((key, usages) -> {
            WrapperUsage first = usages.stream()
                .min(Comparator.comparingInt(WrapperUsage::lineNumber))
                .orElse(usages.get(0));
            rows.add(row(
                "path", key.path(),
                "fqn", key.fqn(),
                "callCount", usages.size(),
                "firstLine", first.lineNumber(),
                "snippet", first.snippet()));
        });

        writeBatched("""
            UNWIND $rows AS r
            MATCH (f:File {path: r.path})
            MATCH (w:Wrapper {fqn: r.fqn})
            MERGE (f)-[rel:USES_WRAPPER]->(w)
            SET rel.callCount = r.callCount,
                rel.firstLine = r.firstLine,
                rel.snippet   = r.snippet
            """, rows, Map.of());

        log.debug("Wrote {} wrapper usage relationships", rows.size());
    }

    /**
     * A destination is keyed by name <em>and</em> system: {@code ORDERS} on Kafka and
     * {@code ORDERS} on ActiveMQ are different queues that happen to share a name, and
     * merging them would invent a dependency between two unrelated subsystems.
     */
    private void writeDestinations(ScanResult result) {
        record Key(String key, String path) {}
        Map<Key, List<DestinationRef>> grouped = new LinkedHashMap<>();
        for (DestinationRef ref : result.destinations()) {
            if (ref.system() == null) {
                continue;
            }
            String key = ref.name() + "|" + ref.system().name();
            grouped.computeIfAbsent(new Key(key, ref.filePath()), k -> new ArrayList<>()).add(ref);
        }

        List<Map<String, Object>> rows = new ArrayList<>(grouped.size());
        grouped.forEach((key, refs) -> {
            DestinationRef first = refs.get(0);
            // A concrete kind beats UNKNOWN: one call site said createQueue() even if the
            // others were generic sends.
            DestinationRef.DestinationKind kind = refs.stream()
                .map(DestinationRef::kind)
                .filter(k -> k != DestinationRef.DestinationKind.UNKNOWN)
                .findFirst()
                .orElse(DestinationRef.DestinationKind.UNKNOWN);

            rows.add(row(
                "key", key.key(),
                "name", first.name(),
                "kind", kind.name(),
                "system", first.system().name(),
                "path", key.path(),
                "refCount", refs.size(),
                "firstLine", first.lineNumber(),
                "snippet", first.snippet()));
        });

        writeBatched("""
            UNWIND $rows AS r
            MERGE (d:Destination {key: r.key})
            SET d.name   = r.name,
                d.kind   = r.kind,
                d.system = r.system
            WITH d, r
            MATCH (s:MessagingSystem {id: r.system})
            MERGE (d)-[:ON]->(s)
            WITH d, r
            MATCH (f:File {path: r.path})
            MERGE (f)-[rel:REFERENCES]->(d)
            SET rel.refCount  = r.refCount,
                rel.firstLine = r.firstLine,
                rel.snippet   = r.snippet
            """, rows, Map.of());

        log.debug("Wrote {} destination references", rows.size());
    }

    private void writeEvidence(ScanResult result) {
        record Key(String path, String system, String role) {}
        Map<Key, List<MessagingEvidence>> grouped = new LinkedHashMap<>();
        for (MessagingEvidence evidence : result.evidence()) {
            grouped.computeIfAbsent(
                new Key(evidence.filePath(), evidence.system().name(), evidence.role().name()),
                k -> new ArrayList<>()).add(evidence);
        }

        List<Map<String, Object>> rows = new ArrayList<>();
        int dropped = 0;
        for (List<MessagingEvidence> group : grouped.values()) {
            // Keep the most convincing evidence when trimming, not an arbitrary prefix.
            List<MessagingEvidence> kept = group.stream()
                .sorted(Comparator.comparingInt((MessagingEvidence e) -> e.kind().weight()).reversed())
                .limit(MAX_EVIDENCE_PER_LINK)
                .toList();
            dropped += group.size() - kept.size();

            for (MessagingEvidence e : kept) {
                rows.add(row(
                    "path", e.filePath(),
                    "system", e.system().name(),
                    "role", e.role().name(),
                    "kind", e.kind().name(),
                    "kindLabel", e.kind().displayName(),
                    "weight", e.kind().weight(),
                    "detail", e.detail(),
                    "snippet", e.snippet(),
                    "className", nullToEmpty(e.className()),
                    "lineNumber", e.lineNumber()));
            }
        }

        writeBatched("""
            UNWIND $rows AS r
            MATCH (f:File {path: r.path})
            MATCH (s:MessagingSystem {id: r.system})
            CREATE (e:Evidence {
                kind:       r.kind,
                kindLabel:  r.kindLabel,
                role:       r.role,
                system:     r.system,
                detail:     r.detail,
                snippet:    r.snippet,
                className:  r.className,
                lineNumber: r.lineNumber,
                weight:     r.weight
            })
            MERGE (f)-[:HAS_EVIDENCE]->(e)
            MERGE (e)-[:ABOUT]->(s)
            """, rows, Map.of());

        if (dropped > 0) {
            log.info("Wrote {} evidence nodes; {} additional observations were summarised away "
                    + "(cap of {} per file/system/role - full counts remain on the relationships)",
                rows.size(), dropped, MAX_EVIDENCE_PER_LINK);
        } else {
            log.debug("Wrote {} evidence nodes", rows.size());
        }
    }

    // ------------------------------------------------------------------
    // Write helpers
    // ------------------------------------------------------------------

    private void write(String cypher, List<Map<String, Object>> rows) {
        writeBatched(cypher, rows, Map.of());
    }

    /** Single-shot statement with scalar parameters and no row list. */
    private void writeSingle(String cypher, Map<String, Object> params) {
        try (Session session = driver.session()) {
            session.executeWrite(tx -> tx.run(cypher, params).consume());
        }
    }

    /**
     * Run {@code cypher} once per batch of rows, merging in any extra scalar parameters.
     * An empty row list is a no-op rather than an error - plenty of scans find no
     * wrappers or no destinations, and that is not a failure.
     */
    private void writeBatched(String cypher, List<Map<String, Object>> rows,
                              Map<String, Object> extraParams) {
        if (rows.isEmpty()) {
            return;
        }
        try (Session session = driver.session()) {
            for (int start = 0; start < rows.size(); start += BATCH_SIZE) {
                List<Map<String, Object>> batch =
                    rows.subList(start, Math.min(rows.size(), start + BATCH_SIZE));
                Map<String, Object> params = new LinkedHashMap<>(extraParams);
                params.put("rows", batch);
                session.executeWrite(tx -> tx.run(cypher, params).consume());
            }
        }
    }

    /** Ordered map literal without Map.of()'s ten-pair ceiling. */
    private static Map<String, Object> row(Object... keyValuePairs) {
        Map<String, Object> map = new LinkedHashMap<>();
        for (int i = 0; i < keyValuePairs.length; i += 2) {
            map.put((String) keyValuePairs[i], keyValuePairs[i + 1]);
        }
        return map;
    }

    /** Neo4J stores nulls as missing properties, which makes queries awkward. */
    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }
}
