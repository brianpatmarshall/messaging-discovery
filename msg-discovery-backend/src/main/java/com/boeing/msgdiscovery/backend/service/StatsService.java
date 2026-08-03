package com.boeing.msgdiscovery.backend.service;

import com.boeing.msgdiscovery.backend.dto.StatsResponse;
import com.boeing.msgdiscovery.backend.dto.TopologyResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.neo4j.driver.AccessMode;
import org.neo4j.driver.Driver;
import org.neo4j.driver.Record;
import org.neo4j.driver.Session;
import org.neo4j.driver.SessionConfig;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Aggregate reads for the dashboard and the topology view.
 *
 * <p>Every statement here runs in a read-only session against the same graph the query
 * console exposes - there is no second source of truth, so a number on the dashboard can
 * always be reproduced by a query the user can see and edit.
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class StatsService {

    /** Rows in the "top N" panels. Enough to be useful, short enough to read at a glance. */
    private static final int TOP_N = 10;

    private final Driver driver;

    /** Everything the dashboard needs, in one round trip's worth of work. */
    public StatsResponse getStats() {
        try (Session session = readSession()) {

            Record totals = session.run("""
                OPTIONAL MATCH (p:Project)   WITH count(p) AS projects
                OPTIONAL MATCH (f:File)      WITH projects, count(f) AS files
                OPTIONAL MATCH (w:Wrapper)   WITH projects, files, count(w) AS wrappers
                OPTIONAL MATCH (d:Destination) WITH projects, files, wrappers, count(d) AS destinations
                OPTIONAL MATCH (e:Evidence)  WITH projects, files, wrappers, destinations, count(e) AS evidence
                OPTIONAL MATCH (s:MessagingSystem)
                WHERE EXISTS { MATCH (s)<-[:USES|DEFINES]-(:File) }
                RETURN projects, files, wrappers, destinations, evidence,
                       count(s) AS systemsInUse
                """).single();

            return StatsResponse.builder()
                .projectCount(totals.get("projects").asLong(0))
                .fileCount(totals.get("files").asLong(0))
                .systemCount(totals.get("systemsInUse").asLong(0))
                .wrapperCount(totals.get("wrappers").asLong(0))
                .destinationCount(totals.get("destinations").asLong(0))
                .evidenceCount(totals.get("evidence").asLong(0))
                .systems(systemStats(session))
                .hotspots(hotspots(session))
                .topWrappers(topWrappers(session))
                .evidenceBreakdown(evidenceBreakdown(session))
                .modules(moduleStats(session))
                .build();

        } catch (Exception e) {
            log.error("Failed to build dashboard stats", e);
            // An empty dashboard beats a stack trace: the health indicator in the header
            // is what tells the user Neo4J is unreachable.
            return StatsResponse.builder()
                .systems(List.of()).hotspots(List.of()).topWrappers(List.of())
                .evidenceBreakdown(List.of()).modules(List.of())
                .build();
        }
    }

    /**
     * Every system, including ones with no findings.
     *
     * <p>Zero rows are load-bearing. "No RabbitMQ anywhere in this estate" is a conclusion
     * someone can act on; a missing row just looks like the query did not run.
     */
    private List<StatsResponse.SystemStat> systemStats(Session session) {
        List<StatsResponse.SystemStat> stats = new ArrayList<>();

        session.run("""
            MATCH (s:MessagingSystem)
            OPTIONAL MATCH (s)<-[:DEFINES]-(definer:File)
            OPTIONAL MATCH (s)<-[u:USES]-(user:File)
            OPTIONAL MATCH (s)<-[:ON]-(d:Destination)
            OPTIONAL MATCH (s)<-[:WRAPS]-(w:Wrapper)
            RETURN s.id          AS id,
                   s.name        AS name,
                   s.vendor      AS vendor,
                   s.category    AS category,
                   s.colorKey    AS colorKey,
                   s.description AS description,
                   count(DISTINCT definer) AS definingFiles,
                   count(DISTINCT user)    AS usingFiles,
                   count(DISTINCT CASE WHEN u.viaWrapper THEN user END) AS viaWrapperFiles,
                   count(DISTINCT d)       AS destinations,
                   count(DISTINCT w)       AS wrappers
            ORDER BY definingFiles + usingFiles DESC, name
            """).forEachRemaining(record -> stats.add(StatsResponse.SystemStat.builder()
                .system(record.get("id").asString(""))
                .displayName(record.get("name").asString(""))
                .vendor(record.get("vendor").asString(""))
                .category(record.get("category").asString(""))
                .colorKey(record.get("colorKey").asString("steel"))
                .description(record.get("description").asString(""))
                .definingFiles(record.get("definingFiles").asLong(0))
                .usingFiles(record.get("usingFiles").asLong(0))
                .viaWrapperFiles(record.get("viaWrapperFiles").asLong(0))
                .destinations(record.get("destinations").asLong(0))
                .wrappers(record.get("wrappers").asLong(0))
                .build()));

        return stats;
    }

    /** Files entangled with more than one system - where migration effort concentrates. */
    private List<StatsResponse.HotspotStat> hotspots(Session session) {
        List<StatsResponse.HotspotStat> hotspots = new ArrayList<>();

        session.run("""
            MATCH (f:File)-[:USES|DEFINES]->(s:MessagingSystem)
            WHERE s.id <> 'HOME_GROWN'
            WITH f, collect(DISTINCT s.name) AS systems
            WHERE size(systems) > 1
            RETURN f.path AS path, f.fileName AS fileName, f.module AS module,
                   systems, size(systems) AS systemCount
            ORDER BY systemCount DESC, fileName
            LIMIT $limit
            """, Map.of("limit", TOP_N))
            .forEachRemaining(record -> hotspots.add(StatsResponse.HotspotStat.builder()
                .path(record.get("path").asString(""))
                .fileName(record.get("fileName").asString(""))
                .module(record.get("module").asString(""))
                .systemCount(record.get("systemCount").asLong(0))
                .systems(record.get("systems").asList(value -> value.asString()))
                .build()));

        return hotspots;
    }

    /** Wrappers by how many files depend on them. */
    private List<StatsResponse.WrapperStat> topWrappers(Session session) {
        List<StatsResponse.WrapperStat> wrappers = new ArrayList<>();

        session.run("""
            MATCH (w:Wrapper)
            OPTIONAL MATCH (dependent:File)-[:USES_WRAPPER]->(w)
            OPTIONAL MATCH (w)-[:WRAPS]->(s:MessagingSystem)
            RETURN w.fqn AS fqn, w.simpleName AS simpleName, w.kind AS kind, w.path AS path,
                   count(DISTINCT dependent) AS dependentFiles,
                   collect(DISTINCT s.name)  AS wraps
            ORDER BY dependentFiles DESC, simpleName
            LIMIT $limit
            """, Map.of("limit", TOP_N))
            .forEachRemaining(record -> wrappers.add(StatsResponse.WrapperStat.builder()
                .fqn(record.get("fqn").asString(""))
                .simpleName(record.get("simpleName").asString(""))
                .kind(record.get("kind").asString(""))
                .path(record.get("path").asString(""))
                .dependentFiles(record.get("dependentFiles").asLong(0))
                .wraps(record.get("wraps").asList(value -> value.asString()))
                .build()));

        return wrappers;
    }

    private List<StatsResponse.EvidenceStat> evidenceBreakdown(Session session) {
        List<StatsResponse.EvidenceStat> breakdown = new ArrayList<>();

        session.run("""
            MATCH (e:Evidence)
            RETURN e.kindLabel AS kind, count(*) AS total
            ORDER BY total DESC
            """).forEachRemaining(record -> breakdown.add(StatsResponse.EvidenceStat.builder()
                .kind(record.get("kind").asString("Unknown"))
                .count(record.get("total").asLong(0))
                .build()));

        return breakdown;
    }

    private List<StatsResponse.ModuleStat> moduleStats(Session session) {
        List<StatsResponse.ModuleStat> modules = new ArrayList<>();

        session.run("""
            MATCH (f:File)-[:USES|DEFINES]->(s:MessagingSystem)
            WHERE f.module <> ''
            RETURN f.module AS module,
                   count(DISTINCT f) AS files,
                   collect(DISTINCT s.name) AS systems
            ORDER BY files DESC
            LIMIT $limit
            """, Map.of("limit", TOP_N))
            .forEachRemaining(record -> modules.add(StatsResponse.ModuleStat.builder()
                .module(record.get("module").asString(""))
                .fileCount(record.get("files").asLong(0))
                .systems(record.get("systems").asList(value -> value.asString()))
                .build()));

        return modules;
    }

    // ------------------------------------------------------------------
    // Topology
    // ------------------------------------------------------------------

    /**
     * The node-link view: systems, wrappers and modules.
     *
     * <p>Rolled up to the module rather than the file. A real estate has hundreds of files
     * touching messaging, and a diagram of those is a hairball nobody can read; at module
     * granularity the same data shows the thing people came to see - which parts of the
     * system depend on which broker, and what sits in between.
     */
    public TopologyResponse getTopology() {
        List<TopologyResponse.TopologyNode> nodes = new ArrayList<>();
        List<TopologyResponse.TopologyEdge> edges = new ArrayList<>();

        try (Session session = readSession()) {

            session.run("""
                MATCH (s:MessagingSystem)
                WHERE EXISTS { MATCH (s)<-[:USES|DEFINES|WRAPS|ON]-() }
                OPTIONAL MATCH (s)<-[:USES|DEFINES]-(f:File)
                RETURN s.id AS id, s.name AS name, s.colorKey AS colorKey,
                       s.vendor AS vendor, count(DISTINCT f) AS weight
                """).forEachRemaining(record -> nodes.add(TopologyResponse.TopologyNode.builder()
                    .id("system:" + record.get("id").asString(""))
                    .label(record.get("name").asString(""))
                    .type("SYSTEM")
                    .colorKey(record.get("colorKey").asString("steel"))
                    .weight(record.get("weight").asLong(0))
                    .detail(record.get("vendor").asString(""))
                    .build()));

            session.run("""
                MATCH (w:Wrapper)
                OPTIONAL MATCH (dependent:File)-[:USES_WRAPPER]->(w)
                RETURN w.fqn AS fqn, w.simpleName AS name, w.kind AS kind,
                       count(DISTINCT dependent) AS weight
                """).forEachRemaining(record -> nodes.add(TopologyResponse.TopologyNode.builder()
                    .id("wrapper:" + record.get("fqn").asString(""))
                    .label(record.get("name").asString(""))
                    .type("WRAPPER")
                    .colorKey("lime")
                    .weight(record.get("weight").asLong(0))
                    .detail(record.get("kind").asString(""))
                    .build()));

            session.run("""
                MATCH (f:File)-[:USES|DEFINES|USES_WRAPPER]->()
                WHERE f.module <> ''
                RETURN f.module AS module, count(DISTINCT f) AS weight
                """).forEachRemaining(record -> nodes.add(TopologyResponse.TopologyNode.builder()
                    .id("module:" + record.get("module").asString(""))
                    .label(record.get("module").asString(""))
                    .type("MODULE")
                    .colorKey("steel")
                    .weight(record.get("weight").asLong(0))
                    .detail(record.get("weight").asLong(0) + " files")
                    .build()));

            // Module -> system, split by whether the dependency is direct or wrapped.
            session.run("""
                MATCH (f:File)-[r:USES|DEFINES]->(s:MessagingSystem)
                WHERE f.module <> ''
                WITH f.module AS module, s.id AS system,
                     CASE
                       WHEN type(r) = 'DEFINES' THEN 'DEFINES'
                       WHEN r.viaWrapper        THEN 'VIA_WRAPPER'
                       ELSE 'USES'
                     END AS kind,
                     count(DISTINCT f) AS weight
                RETURN module, system, kind, sum(weight) AS weight
                """).forEachRemaining(record -> edges.add(TopologyResponse.TopologyEdge.builder()
                    .source("module:" + record.get("module").asString(""))
                    .target("system:" + record.get("system").asString(""))
                    .kind(record.get("kind").asString("USES"))
                    .weight(record.get("weight").asLong(0))
                    .build()));

            session.run("""
                MATCH (f:File)-[:USES_WRAPPER]->(w:Wrapper)
                WHERE f.module <> ''
                RETURN f.module AS module, w.fqn AS wrapper, count(DISTINCT f) AS weight
                """).forEachRemaining(record -> edges.add(TopologyResponse.TopologyEdge.builder()
                    .source("module:" + record.get("module").asString(""))
                    .target("wrapper:" + record.get("wrapper").asString(""))
                    .kind("USES")
                    .weight(record.get("weight").asLong(0))
                    .build()));

            session.run("""
                MATCH (w:Wrapper)-[:WRAPS]->(s:MessagingSystem)
                RETURN w.fqn AS wrapper, s.id AS system
                """).forEachRemaining(record -> edges.add(TopologyResponse.TopologyEdge.builder()
                    .source("wrapper:" + record.get("wrapper").asString(""))
                    .target("system:" + record.get("system").asString(""))
                    .kind("WRAPS")
                    .weight(1)
                    .build()));

        } catch (Exception e) {
            log.error("Failed to build topology", e);
        }

        return TopologyResponse.builder().nodes(nodes).edges(edges).build();
    }

    /** Health probe used by the header indicator and by Docker's healthcheck. */
    public Map<String, Object> health() {
        Map<String, Object> health = new LinkedHashMap<>();
        try (Session session = readSession()) {
            long files = session.run("MATCH (f:File) RETURN count(f) AS total")
                .single().get("total").asLong();
            health.put("status", "healthy");
            health.put("database", "connected");
            health.put("fileCount", files);
        } catch (Exception e) {
            health.put("status", "unhealthy");
            health.put("database", "unreachable");
            health.put("error", e.getMessage());
        }
        return health;
    }

    private Session readSession() {
        return driver.session(SessionConfig.builder()
            .withDefaultAccessMode(AccessMode.READ)
            .build());
    }
}
