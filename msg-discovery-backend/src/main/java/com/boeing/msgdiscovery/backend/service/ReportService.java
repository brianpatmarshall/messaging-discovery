package com.boeing.msgdiscovery.backend.service;

import com.boeing.msgdiscovery.backend.dto.ReportResponse;
import com.boeing.msgdiscovery.model.MessagingSystem;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.neo4j.driver.AccessMode;
import org.neo4j.driver.Driver;
import org.neo4j.driver.Session;
import org.neo4j.driver.SessionConfig;
import org.neo4j.driver.Value;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Assembles the developer report.
 *
 * <p>Reads the same graph the query console exposes, so every number in the report is
 * reproducible from a query the user can see and edit — there is no second source of truth.
 *
 * <p>The per-file evidence is capped rather than exhaustive. A file with forty
 * {@code send()} calls proves nothing more than one with five, and a report that printed
 * all forty would bury the useful lines. The full trail stays available in the
 * <em>Evidence Trail</em> query.
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class ReportService {

    /** Evidence lines printed per file, per system. Enough to act on, short enough to read. */
    private static final int EVIDENCE_PER_FILE = 6;

    /** Wrapper dependants listed before the report starts summarising. */
    private static final int DEPENDENTS_PER_WRAPPER = 40;

    private final Driver driver;

    /**
     * Build a report.
     *
     * @param systemIds systems to include; empty or null means every system with findings
     * @param minConfidence drop links weaker than this, so a report can be tightened to
     *                      only what the tool is sure about
     * @param includeEvidence when false, omit per-line evidence for a shorter summary
     */
    public ReportResponse generate(List<String> systemIds, int minConfidence, boolean includeEvidence) {
        List<String> systems = normaliseSystems(systemIds);

        try (Session session = readSession()) {
            List<ReportResponse.ProjectInfo> projects = projects(session);

            List<ReportResponse.SystemReport> systemReports =
                systemReports(session, systems, minConfidence, includeEvidence);
            List<ReportResponse.WrapperReport> wrappers = wrappers(session, systems);
            List<ReportResponse.EndpointFinding> endpoints = hardcodedEndpoints(session, systems);
            List<ReportResponse.HotspotFile> hotspots = multiSystemFiles(session, systems);
            List<ReportResponse.LeakFinding> leaks = leakyAbstractions(session, systems);

            return ReportResponse.builder()
                .generatedAt(LocalDateTime.now())
                .projects(projects)
                .summary(summarise(systemReports, wrappers, endpoints, hotspots, leaks))
                .systems(systemReports)
                .wrappers(wrappers)
                .hardcodedEndpoints(endpoints)
                .multiSystemFiles(hotspots)
                .leakyAbstractions(leaks)
                .build();
        }
    }

    /** Empty selection means "everything we know about", which is the useful default. */
    private List<String> normaliseSystems(List<String> requested) {
        if (requested == null || requested.isEmpty()) {
            return java.util.Arrays.stream(MessagingSystem.values()).map(Enum::name).toList();
        }
        // Filter to known ids so a typo in a query string cannot produce a silently empty report.
        List<String> known = requested.stream()
            .filter(id -> MessagingSystem.fromId(id) != null)
            .map(id -> MessagingSystem.fromId(id).name())
            .distinct()
            .toList();
        return known.isEmpty() ? normaliseSystems(null) : known;
    }

    // ------------------------------------------------------------------

    private List<ReportResponse.ProjectInfo> projects(Session session) {
        List<ReportResponse.ProjectInfo> projects = new ArrayList<>();
        session.run("""
            MATCH (p:Project)
            OPTIONAL MATCH (p)-[:CONTAINS]->(f:File)
            RETURN p.name AS name, p.rootPath AS rootPath,
                   toString(p.scannedAt) AS scannedAt, count(f) AS files
            ORDER BY p.name
            """).forEachRemaining(r -> projects.add(ReportResponse.ProjectInfo.builder()
                .name(r.get("name").asString(""))
                .rootPath(r.get("rootPath").asString(""))
                .scannedAt(r.get("scannedAt").asString(""))
                .filesWithFindings(r.get("files").asLong(0))
                .build()));
        return projects;
    }

    private List<ReportResponse.SystemReport> systemReports(
            Session session, List<String> systems, int minConfidence, boolean includeEvidence) {

        Map<String, List<ReportResponse.FileEntry>> defining =
            filesByRole(session, systems, "DEFINES", minConfidence, includeEvidence);
        Map<String, List<ReportResponse.FileEntry>> using =
            filesByRole(session, systems, "USES", minConfidence, includeEvidence);
        Map<String, List<ReportResponse.DestinationEntry>> destinations = destinations(session, systems);

        List<ReportResponse.SystemReport> reports = new ArrayList<>();

        // Iterate the enum so section order is stable between runs, not query-plan order.
        for (MessagingSystem system : MessagingSystem.values()) {
            if (!systems.contains(system.name())) {
                continue;
            }
            List<ReportResponse.FileEntry> defines = defining.getOrDefault(system.name(), List.of());
            List<ReportResponse.FileEntry> uses = using.getOrDefault(system.name(), List.of());
            List<ReportResponse.DestinationEntry> dests =
                destinations.getOrDefault(system.name(), List.of());

            // A system with nothing to say is left out entirely; the dashboard is where
            // "we found no RabbitMQ" belongs, not a section of empty tables.
            if (defines.isEmpty() && uses.isEmpty() && dests.isEmpty()) {
                continue;
            }

            reports.add(ReportResponse.SystemReport.builder()
                .system(system.name())
                .displayName(system.displayName())
                .vendor(system.vendor())
                .category(system.category())
                .colorKey(system.colorKey())
                .description(system.description())
                .definingCount(defines.size())
                .usingCount(uses.size())
                .viaWrapperCount((int) uses.stream()
                    .filter(f -> "via wrapper".equals(f.access())).count())
                .definingFiles(defines)
                .usingFiles(uses)
                .destinations(dests)
                .build());
        }
        return reports;
    }

    /**
     * Files linked to each system in the given role, with their evidence and destinations.
     *
     * <p>One query for all systems rather than one per system: the result set is small and
     * a round trip per system would dominate the report's cost.
     */
    private Map<String, List<ReportResponse.FileEntry>> filesByRole(
            Session session, List<String> systems, String relationship,
            int minConfidence, boolean includeEvidence) {

        String cypher = """
            MATCH (f:File)-[r:%s]->(s:MessagingSystem)
            WHERE s.id IN $systems AND r.confidence >= $minConfidence
            OPTIONAL MATCH (f)-[:USES_WRAPPER]->(w:Wrapper)-[:WRAPS]->(s)
            OPTIONAL MATCH (f)-[:REFERENCES]->(d:Destination)-[:ON]->(s)
            OPTIONAL MATCH (f)-[:HAS_EVIDENCE]->(e:Evidence)-[:ABOUT]->(s)
            WITH f, r, s,
                 collect(DISTINCT w.simpleName)  AS viaWrappers,
                 collect(DISTINCT d.name)        AS destinations,
                 [x IN collect(DISTINCT {
                     kind: e.kindLabel, role: e.role, detail: e.detail,
                     line: e.lineNumber, snippet: e.snippet, weight: e.weight
                 }) WHERE x.detail IS NOT NULL] AS evidence
            RETURN s.id          AS system,
                   f.path        AS path,
                   f.fileName    AS fileName,
                   f.module      AS module,
                   f.fqn         AS fqn,
                   f.packageName AS packageName,
                   f.fileType    AS fileType,
                   r.confidence  AS confidence,
                   r.viaWrapper  AS viaWrapper,
                   r.topEvidence AS topEvidence,
                   viaWrappers, destinations, evidence
            ORDER BY r.confidence DESC, f.module, f.fileName
            """.formatted(relationship);

        Map<String, List<ReportResponse.FileEntry>> byMessagingSystem = new LinkedHashMap<>();

        session.run(cypher, Map.of("systems", systems, "minConfidence", minConfidence))
            .forEachRemaining(r -> {
                List<ReportResponse.EvidenceEntry> evidence = includeEvidence
                    ? readEvidence(r.get("evidence"))
                    : List.of();

                ReportResponse.FileEntry entry = ReportResponse.FileEntry.builder()
                    .path(r.get("path").asString(""))
                    .fileName(r.get("fileName").asString(""))
                    .module(r.get("module").asString(""))
                    .fqn(r.get("fqn").asString(""))
                    .packageName(r.get("packageName").asString(""))
                    .fileType(r.get("fileType").asString(""))
                    .confidence(r.get("confidence").asInt(0))
                    .access(r.get("viaWrapper").asBoolean(false) ? "via wrapper" : "direct")
                    .viaWrappers(stringList(r.get("viaWrappers")))
                    .topEvidence(r.get("topEvidence").asString(""))
                    .evidence(evidence)
                    .destinations(stringList(r.get("destinations")))
                    .build();

                byMessagingSystem
                    .computeIfAbsent(r.get("system").asString(""), k -> new ArrayList<>())
                    .add(entry);
            });

        return byMessagingSystem;
    }

    /** Strongest evidence first, then capped — a truncated list should keep the best lines. */
    private List<ReportResponse.EvidenceEntry> readEvidence(Value value) {
        if (value == null || value.isNull()) {
            return List.of();
        }
        return value.asList(Value::asMap).stream()
            .sorted((a, b) -> Long.compare(asLong(b.get("weight")), asLong(a.get("weight"))))
            .limit(EVIDENCE_PER_FILE)
            .map(m -> ReportResponse.EvidenceEntry.builder()
                .kind(asString(m.get("kind")))
                .role(asString(m.get("role")))
                .detail(asString(m.get("detail")))
                .line((int) asLong(m.get("line")))
                .snippet(asString(m.get("snippet")))
                .build())
            .toList();
    }

    private Map<String, List<ReportResponse.DestinationEntry>> destinations(
            Session session, List<String> systems) {

        Map<String, List<ReportResponse.DestinationEntry>> byMessagingSystem = new LinkedHashMap<>();

        session.run("""
            MATCH (d:Destination)-[:ON]->(s:MessagingSystem)
            WHERE s.id IN $systems
            OPTIONAL MATCH (f:File)-[:REFERENCES]->(d)
            RETURN s.id AS system, d.name AS name, d.kind AS kind,
                   count(DISTINCT f) AS files,
                   [m IN collect(DISTINCT f.module) WHERE m <> ''] AS modules
            ORDER BY files DESC, d.name
            """, Map.of("systems", systems))
            .forEachRemaining(r -> byMessagingSystem
                .computeIfAbsent(r.get("system").asString(""), k -> new ArrayList<>())
                .add(ReportResponse.DestinationEntry.builder()
                    .name(r.get("name").asString(""))
                    .kind(r.get("kind").asString(""))
                    .referencedByFiles(r.get("files").asInt(0))
                    .modules(stringList(r.get("modules")))
                    .build()));

        return byMessagingSystem;
    }

    private List<ReportResponse.WrapperReport> wrappers(Session session, List<String> systems) {
        List<ReportResponse.WrapperReport> wrappers = new ArrayList<>();

        session.run("""
            MATCH (w:Wrapper)-[:WRAPS]->(s:MessagingSystem)
            WHERE s.id IN $systems
            WITH w, collect(DISTINCT s.name) AS wraps
            OPTIONAL MATCH (declaring:File)-[:DECLARES]->(w)
            OPTIONAL MATCH (dep:File)-[u:USES_WRAPPER]->(w)
            WITH w, wraps, declaring,
                 [x IN collect(DISTINCT {
                     path: dep.path, fileName: dep.fileName, module: dep.module,
                     callCount: u.callCount, firstLine: u.firstLine
                 }) WHERE x.path IS NOT NULL] AS dependents
            RETURN w.fqn AS fqn, w.simpleName AS simpleName, w.kind AS kind,
                   w.path AS path, w.confidence AS confidence, w.apiMethods AS apiMethods,
                   declaring.module AS module, wraps, dependents
            ORDER BY size(dependents) DESC, w.simpleName
            """, Map.of("systems", systems))
            .forEachRemaining(r -> {
                List<Map<String, Object>> raw = r.get("dependents").isNull()
                    ? List.of()
                    : r.get("dependents").asList(Value::asMap);

                List<ReportResponse.DependentFile> dependents = raw.stream()
                    .sorted((a, b) -> Long.compare(asLong(b.get("callCount")), asLong(a.get("callCount"))))
                    .limit(DEPENDENTS_PER_WRAPPER)
                    .map(m -> ReportResponse.DependentFile.builder()
                        .path(asString(m.get("path")))
                        .fileName(asString(m.get("fileName")))
                        .module(asString(m.get("module")))
                        .callCount((int) asLong(m.get("callCount")))
                        .firstLine((int) asLong(m.get("firstLine")))
                        .build())
                    .toList();

                wrappers.add(ReportResponse.WrapperReport.builder()
                    .fqn(r.get("fqn").asString(""))
                    .simpleName(r.get("simpleName").asString(""))
                    .kind(r.get("kind").asString(""))
                    .path(r.get("path").asString(""))
                    .module(r.get("module").asString(""))
                    .confidence(r.get("confidence").asInt(0))
                    .wraps(stringList(r.get("wraps")))
                    .apiMethods(stringList(r.get("apiMethods")))
                    .dependentCount(raw.size())
                    .dependents(dependents)
                    .build());
            });

        return wrappers;
    }

    private List<ReportResponse.EndpointFinding> hardcodedEndpoints(Session session, List<String> systems) {
        List<ReportResponse.EndpointFinding> findings = new ArrayList<>();

        session.run("""
            MATCH (f:File)-[:HAS_EVIDENCE]->(e:Evidence)-[:ABOUT]->(s:MessagingSystem)
            WHERE s.id IN $systems
              AND e.kind = 'STRING_LITERAL'
              AND e.detail =~ '(?i).*(://|:\\\\d{4,5}).*'
            RETURN s.name AS system, e.detail AS endpoint, f.fileName AS fileName,
                   f.fileType AS fileType, f.module AS module,
                   e.lineNumber AS line, f.path AS path
            ORDER BY system, module, fileName, line
            """, Map.of("systems", systems))
            .forEachRemaining(r -> findings.add(ReportResponse.EndpointFinding.builder()
                .system(r.get("system").asString(""))
                .endpoint(r.get("endpoint").asString(""))
                .fileName(r.get("fileName").asString(""))
                .fileType(r.get("fileType").asString(""))
                .module(r.get("module").asString(""))
                .line(r.get("line").asInt(0))
                .path(r.get("path").asString(""))
                .build()));

        return findings;
    }

    private List<ReportResponse.HotspotFile> multiSystemFiles(Session session, List<String> systems) {
        List<ReportResponse.HotspotFile> hotspots = new ArrayList<>();

        session.run("""
            MATCH (f:File)-[:USES|DEFINES]->(s:MessagingSystem)
            WHERE s.id IN $systems AND s.id <> 'HOME_GROWN'
            WITH f, collect(DISTINCT s.name) AS names
            WHERE size(names) > 1
            RETURN f.path AS path, f.fileName AS fileName, f.module AS module, names
            ORDER BY size(names) DESC, f.module, f.fileName
            """, Map.of("systems", systems))
            .forEachRemaining(r -> hotspots.add(ReportResponse.HotspotFile.builder()
                .path(r.get("path").asString(""))
                .fileName(r.get("fileName").asString(""))
                .module(r.get("module").asString(""))
                .systems(stringList(r.get("names")))
                .build()));

        return hotspots;
    }

    private List<ReportResponse.LeakFinding> leakyAbstractions(Session session, List<String> systems) {
        List<ReportResponse.LeakFinding> leaks = new ArrayList<>();

        session.run("""
            MATCH (f:File)-[:USES_WRAPPER]->(w:Wrapper)-[:WRAPS]->(s:MessagingSystem)
            WHERE s.id IN $systems
            MATCH (f)-[direct:USES]->(s)
            WHERE direct.viaWrapper = false
            RETURN f.path AS path, f.fileName AS fileName, f.module AS module,
                   s.name AS system, w.simpleName AS wrapper,
                   direct.topEvidence AS directUsage
            ORDER BY f.module, f.fileName
            """, Map.of("systems", systems))
            .forEachRemaining(r -> leaks.add(ReportResponse.LeakFinding.builder()
                .path(r.get("path").asString(""))
                .fileName(r.get("fileName").asString(""))
                .module(r.get("module").asString(""))
                .system(r.get("system").asString(""))
                .wrapper(r.get("wrapper").asString(""))
                .directUsage(r.get("directUsage").asString(""))
                .build()));

        return leaks;
    }

    // ------------------------------------------------------------------

    private ReportResponse.Summary summarise(
            List<ReportResponse.SystemReport> systems,
            List<ReportResponse.WrapperReport> wrappers,
            List<ReportResponse.EndpointFinding> endpoints,
            List<ReportResponse.HotspotFile> hotspots,
            List<ReportResponse.LeakFinding> leaks) {

        // Count distinct files, not rows: one file linked to three systems is one file.
        Set<String> definingPaths = new LinkedHashSet<>();
        Set<String> usingPaths = new LinkedHashSet<>();
        Set<String> viaWrapperPaths = new LinkedHashSet<>();
        Set<String> modules = new LinkedHashSet<>();
        Set<String> destinationNames = new LinkedHashSet<>();

        for (ReportResponse.SystemReport system : systems) {
            system.definingFiles().forEach(f -> {
                definingPaths.add(f.path());
                if (!f.module().isEmpty()) modules.add(f.module());
            });
            system.usingFiles().forEach(f -> {
                usingPaths.add(f.path());
                if ("via wrapper".equals(f.access())) viaWrapperPaths.add(f.path());
                if (!f.module().isEmpty()) modules.add(f.module());
            });
            system.destinations().forEach(d -> destinationNames.add(system.system() + "|" + d.name()));
        }

        return ReportResponse.Summary.builder()
            .systemsCovered(systems.size())
            .definingFiles(definingPaths.size())
            .usingFiles(usingPaths.size())
            .viaWrapperFiles(viaWrapperPaths.size())
            .wrappers(wrappers.size())
            .destinations(destinationNames.size())
            .modules(modules.size())
            .hardcodedEndpoints(endpoints.size())
            .multiSystemFiles(hotspots.size())
            .leakyAbstractions(leaks.size())
            .build();
    }

    private Session readSession() {
        return driver.session(SessionConfig.builder().withDefaultAccessMode(AccessMode.READ).build());
    }

    private List<String> stringList(Value value) {
        if (value == null || value.isNull()) {
            return List.of();
        }
        return value.asList(Value::asString).stream()
            .filter(s -> s != null && !s.isEmpty())
            .distinct()
            .toList();
    }

    private static String asString(Object value) {
        return value == null ? "" : String.valueOf(value);
    }

    private static long asLong(Object value) {
        return value instanceof Number number ? number.longValue() : 0L;
    }
}
