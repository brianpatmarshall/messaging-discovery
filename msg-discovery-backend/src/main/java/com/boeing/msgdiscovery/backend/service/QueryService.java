package com.boeing.msgdiscovery.backend.service;

import com.boeing.msgdiscovery.backend.dto.QueryDtos.PreCannedQuery;
import com.boeing.msgdiscovery.backend.dto.QueryDtos.QueryRequest;
import com.boeing.msgdiscovery.backend.dto.QueryDtos.QueryResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.neo4j.driver.Driver;
import org.neo4j.driver.Record;
import org.neo4j.driver.Result;
import org.neo4j.driver.Session;
import org.neo4j.driver.SessionConfig;
import org.neo4j.driver.AccessMode;
import org.neo4j.driver.types.Node;
import org.neo4j.driver.types.Relationship;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * The curated questions, plus an escape hatch for people who want their own.
 *
 * <p>The pre-canned set is the product. Most people who need to know what messaging their
 * estate runs on do not write Cypher, and asking them to learn it in order to get an answer
 * defeats the point of building the graph. Each query below is a question someone actually
 * asks on a migration, phrased in their words rather than the schema's.
 *
 * <p>Every query is also shown in the editor when selected, so the pre-canned set doubles
 * as a worked tutorial: users start by running "Hidden Dependencies", then edit the system
 * id, then start writing their own.
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class QueryService {

    private final Driver driver;

    /**
     * Guard against writes in ad-hoc queries.
     *
     * <p>Word boundaries matter: a naive {@code contains("CREATE")} check rejects the
     * perfectly innocent {@code MATCH (f:File) WHERE f.path CONTAINS 'CreateOrder'}, and a
     * tool that refuses valid questions gets worked around rather than trusted. Real
     * enforcement is the read-only session below - this check exists to give a clear error
     * instead of a driver stack trace.
     */
    private static final Pattern WRITE_CLAUSE = Pattern.compile(
        "(?i)\\b(CREATE|MERGE|DELETE|DETACH|SET|REMOVE|DROP|LOAD\\s+CSV|CALL\\s*\\{[^}]*}\\s*IN\\s+TRANSACTIONS)\\b");

    /** Rows returned to the browser. Beyond this a table is a download, not a view. */
    private static final int MAX_ROWS = 2_000;

    private static final List<PreCannedQuery> QUERIES = List.of(

        // ==============================================================
        // INVENTORY - what have we got?
        // ==============================================================

        PreCannedQuery.builder()
            .id("systems-overview")
            .name("Messaging Systems Overview")
            .description("Every system we recognise, with how many files define it, use it, "
                + "and reach it only through an in-house wrapper. Start here.")
            .category("INVENTORY")
            .cypher("""
                MATCH (s:MessagingSystem)
                OPTIONAL MATCH (s)<-[:DEFINES]-(definer:File)
                OPTIONAL MATCH (s)<-[u:USES]-(user:File)
                OPTIONAL MATCH (s)<-[:ON]-(d:Destination)
                RETURN s.name                                          AS system,
                       s.vendor                                        AS vendor,
                       s.category                                      AS category,
                       count(DISTINCT definer)                         AS definedIn,
                       count(DISTINCT user)                            AS usedIn,
                       count(DISTINCT CASE WHEN u.viaWrapper THEN user END) AS onlyViaWrapper,
                       count(DISTINCT d)                               AS destinations
                ORDER BY usedIn + definedIn DESC
                """)
            .build(),

        PreCannedQuery.builder()
            .id("definition-sites")
            .name("Where Systems Are Defined")
            .description("The files that actually stand messaging up - connection factories, "
                + "broker URLs, listener container config. On a migration these are the ones "
                + "you rewrite by hand.")
            .category("INVENTORY")
            .cypher("""
                MATCH (f:File)-[r:DEFINES]->(s:MessagingSystem)
                RETURN s.name       AS system,
                       f.fileName   AS file,
                       f.module     AS module,
                       r.confidence AS confidence,
                       r.topEvidence AS evidence,
                       f.path       AS filePath
                ORDER BY s.name, r.confidence DESC
                """)
            .build(),

        PreCannedQuery.builder()
            .id("consumer-files")
            .name("Who Uses What")
            .description("Every file that consumes messaging, and whether it talks to the "
                + "broker directly or goes through an in-house abstraction.")
            .category("INVENTORY")
            .cypher("""
                MATCH (f:File)-[r:USES]->(s:MessagingSystem)
                RETURN s.name        AS system,
                       f.fileName    AS file,
                       f.module      AS module,
                       CASE WHEN r.viaWrapper THEN 'via wrapper' ELSE 'direct' END AS access,
                       r.confidence  AS confidence,
                       r.topEvidence AS evidence,
                       f.path        AS filePath
                ORDER BY s.name, access, f.fileName
                """)
            .build(),

        PreCannedQuery.builder()
            .id("systems-by-module")
            .name("Systems by Module")
            .description("Which build module talks to which broker. The fastest way to see "
                + "whether messaging is contained in one place or spread across everything.")
            .category("INVENTORY")
            .cypher("""
                MATCH (f:File)-[:USES|DEFINES]->(s:MessagingSystem)
                WHERE f.module <> ''
                WITH f.module AS module,
                     collect(DISTINCT s.name) AS systems,
                     count(DISTINCT f) AS files
                RETURN module, systems, size(systems) AS systemCount, files
                ORDER BY systemCount DESC, files DESC
                """)
            .build(),

        // ==============================================================
        // WRAPPERS - the in-house layer
        // ==============================================================

        PreCannedQuery.builder()
            .id("home-grown-wrappers")
            .name("Home-Grown Wrappers")
            .description("In-house classes that hide a real broker behind a local API, and "
                + "what each one sits on top of.")
            .category("WRAPPERS")
            .cypher("""
                MATCH (w:Wrapper)-[:WRAPS]->(s:MessagingSystem)
                OPTIONAL MATCH (dependent:File)-[:USES_WRAPPER]->(w)
                RETURN w.simpleName            AS wrapper,
                       w.kind                  AS kind,
                       collect(DISTINCT s.name) AS wraps,
                       count(DISTINCT dependent) AS dependentFiles,
                       w.apiMethods            AS api,
                       w.confidence            AS confidence,
                       w.path                  AS filePath
                ORDER BY dependentFiles DESC, wrapper
                """)
            .build(),

        PreCannedQuery.builder()
            .id("wrapper-blast-radius")
            .name("Wrapper Blast Radius")
            .description("How many files would notice if a wrapper changed. High numbers are "
                + "good news: one file to rewrite instead of hundreds.")
            .category("WRAPPERS")
            .cypher("""
                MATCH (caller:File)-[u:USES_WRAPPER]->(w:Wrapper)
                OPTIONAL MATCH (w)-[:WRAPS]->(s:MessagingSystem)
                WITH w,
                     count(DISTINCT caller)          AS dependentFiles,
                     sum(u.callCount)                AS totalCallSites,
                     collect(DISTINCT s.name)        AS wraps,
                     collect(DISTINCT caller.module) AS modules
                RETURN w.simpleName AS wrapper,
                       wraps,
                       dependentFiles,
                       totalCallSites,
                       size(modules) AS modulesAffected,
                       w.path        AS filePath
                ORDER BY dependentFiles DESC
                """)
            .build(),

        PreCannedQuery.builder()
            .id("hidden-dependencies")
            .name("Hidden Dependencies")
            .description("Files that depend on a broker without ever naming it - they only "
                + "reach it through a wrapper. A text search for the vendor will never find "
                + "these, which is the whole reason this tool exists.")
            .category("WRAPPERS")
            .cypher("""
                MATCH (f:File)-[u:USES {viaWrapper: true}]->(s:MessagingSystem)
                WHERE s.id <> 'HOME_GROWN'
                MATCH (f)-[:USES_WRAPPER]->(w:Wrapper)-[:WRAPS]->(s)
                RETURN s.name        AS hiddenSystem,
                       f.fileName    AS file,
                       f.module      AS module,
                       w.simpleName  AS reachedVia,
                       f.path        AS filePath
                ORDER BY hiddenSystem, module, file
                """)
            .build(),

        PreCannedQuery.builder()
            .id("leaky-abstractions")
            .name("Leaky Abstractions")
            .description("Files that use a wrapper AND go around it to the vendor API. Every "
                + "one is a place the abstraction failed to cover a case - and a file a "
                + "broker swap would break.")
            .category("WRAPPERS")
            .cypher("""
                MATCH (f:File)-[:USES_WRAPPER]->(w:Wrapper)-[:WRAPS]->(s:MessagingSystem)
                MATCH (f)-[direct:USES]->(s)
                WHERE direct.viaWrapper = false
                RETURN f.fileName     AS file,
                       f.module       AS module,
                       s.name         AS system,
                       w.simpleName   AS wrapper,
                       direct.topEvidence AS directUsage,
                       f.path         AS filePath
                ORDER BY module, file
                """)
            .build(),

        PreCannedQuery.builder()
            .id("multi-system-wrappers")
            .name("Wrappers Hiding More Than One System")
            .description("An in-house class sitting on two brokers at once. Usually a "
                + "half-finished migration, and always worth a look.")
            .category("WRAPPERS")
            .cypher("""
                MATCH (w:Wrapper)-[:WRAPS]->(s:MessagingSystem)
                WHERE s.id <> 'HOME_GROWN'
                WITH w, collect(DISTINCT s.name) AS systems
                WHERE size(systems) > 1
                OPTIONAL MATCH (f:File)-[:USES_WRAPPER]->(w)
                RETURN w.simpleName  AS wrapper,
                       systems,
                       size(systems) AS systemCount,
                       count(DISTINCT f) AS dependentFiles,
                       w.path        AS filePath
                ORDER BY systemCount DESC, dependentFiles DESC
                """)
            .build(),

        // ==============================================================
        // DESTINATIONS - queues and topics
        // ==============================================================

        PreCannedQuery.builder()
            .id("all-destinations")
            .name("All Queues & Topics")
            .description("Every destination name found in the codebase, and which system it "
                + "lives on.")
            .category("DESTINATIONS")
            .cypher("""
                MATCH (d:Destination)-[:ON]->(s:MessagingSystem)
                OPTIONAL MATCH (f:File)-[:REFERENCES]->(d)
                RETURN d.name  AS destination,
                       d.kind  AS kind,
                       s.name  AS system,
                       count(DISTINCT f) AS referencedByFiles,
                       collect(DISTINCT f.module)[0..5] AS modules
                ORDER BY referencedByFiles DESC, destination
                """)
            .build(),

        PreCannedQuery.builder()
            .id("shared-destinations")
            .name("Shared Destinations")
            .description("Queues and topics touched by more than one module - the real "
                + "integration points between subsystems, and the ones no import graph shows.")
            .category("DESTINATIONS")
            .cypher("""
                MATCH (f:File)-[:REFERENCES]->(d:Destination)-[:ON]->(s:MessagingSystem)
                WHERE f.module <> ''
                WITH d, s, collect(DISTINCT f.module) AS modules, count(DISTINCT f) AS files
                WHERE size(modules) > 1
                RETURN d.name AS destination,
                       d.kind AS kind,
                       s.name AS system,
                       modules,
                       size(modules) AS moduleCount,
                       files
                ORDER BY moduleCount DESC, files DESC
                """)
            .build(),

        PreCannedQuery.builder()
            .id("destinations-by-file")
            .name("Destinations by File")
            .description("Which file names which queue, with the line to look at.")
            .category("DESTINATIONS")
            .cypher("""
                MATCH (f:File)-[r:REFERENCES]->(d:Destination)-[:ON]->(s:MessagingSystem)
                RETURN f.fileName  AS file,
                       d.name      AS destination,
                       d.kind      AS kind,
                       s.name      AS system,
                       r.firstLine AS line,
                       r.refCount  AS references,
                       f.path      AS filePath
                ORDER BY file, destination
                """)
            .build(),

        // ==============================================================
        // MIGRATION - what will this cost?
        // ==============================================================

        PreCannedQuery.builder()
            .id("legacy-jbossmq")
            .name("Legacy JBossMQ Footprint")
            .description("Everything still tied to JBossMQ, JBoss Messaging or HornetQ, "
                + "sorted so the files needing hand-work come first.")
            .category("MIGRATION")
            .cypher("""
                MATCH (f:File)-[r:USES|DEFINES]->(s:MessagingSystem {id: 'JBOSSMQ'})
                RETURN f.fileName    AS file,
                       f.module      AS module,
                       type(r)       AS relationship,
                       CASE WHEN r.viaWrapper THEN 'via wrapper' ELSE 'direct' END AS access,
                       r.confidence  AS confidence,
                       r.topEvidence AS evidence,
                       f.path        AS filePath
                ORDER BY access, relationship, confidence DESC
                """)
            .build(),

        PreCannedQuery.builder()
            .id("hardcoded-endpoints")
            .name("Hardcoded Broker Endpoints")
            .description("Broker URLs and host:port pairs written into source or config. "
                + "Every one is a deployment that cannot move without a code change.")
            .category("MIGRATION")
            .cypher("""
                MATCH (f:File)-[:HAS_EVIDENCE]->(e:Evidence)-[:ABOUT]->(s:MessagingSystem)
                WHERE e.kind = 'STRING_LITERAL' AND e.detail =~ '(?i).*(://|:\\\\d{4,5}).*'
                RETURN s.name       AS system,
                       e.detail     AS endpoint,
                       f.fileName   AS file,
                       f.fileType   AS fileType,
                       e.lineNumber AS line,
                       f.path       AS filePath
                ORDER BY system, file, line
                """)
            .build(),

        PreCannedQuery.builder()
            .id("dual-stack-files")
            .name("Files Touching Multiple Systems")
            .description("Single files that talk to more than one broker. These are the "
                + "hardest things to move and the easiest to overlook.")
            .category("MIGRATION")
            .cypher("""
                MATCH (f:File)-[:USES|DEFINES]->(s:MessagingSystem)
                WHERE s.id <> 'HOME_GROWN'
                WITH f, collect(DISTINCT s.name) AS systems
                WHERE size(systems) > 1
                RETURN f.fileName   AS file,
                       f.module     AS module,
                       systems,
                       size(systems) AS systemCount,
                       f.path       AS filePath
                ORDER BY systemCount DESC, module, file
                """)
            .build(),

        PreCannedQuery.builder()
            .id("unattributed-jms")
            .name("Vendor-Neutral JMS, Broker Unknown")
            .description("Code written against the JMS API alone, with no vendor evidence "
                + "anywhere in the file. The broker is chosen at deploy time by JNDI - "
                + "which means the answer is in an app server config, not in the repository.")
            .category("MIGRATION")
            .cypher("""
                MATCH (f:File)-[:USES|DEFINES]->(:MessagingSystem {id: 'JMS_GENERIC'})
                WHERE NOT EXISTS {
                    MATCH (f)-[:USES|DEFINES]->(other:MessagingSystem)
                    WHERE other.id <> 'JMS_GENERIC' AND other.id <> 'HOME_GROWN'
                }
                OPTIONAL MATCH (f)-[:REFERENCES]->(d:Destination)
                RETURN f.fileName AS file,
                       f.module   AS module,
                       collect(DISTINCT d.name)[0..8] AS destinations,
                       f.path     AS filePath
                ORDER BY module, file
                """)
            .build(),

        PreCannedQuery.builder()
            .id("declared-not-used")
            .name("Declared But Never Used")
            .description("Modules whose build file pulls in a messaging client that no code "
                + "in that module appears to use. Either dead weight, or usage hidden behind "
                + "something the scanner has not connected yet.")
            .category("MIGRATION")
            .cypher("""
                MATCH (build:File {fileType: 'BUILD'})-[:DEFINES]->(s:MessagingSystem)
                WITH build, s, build.module AS module
                WHERE NOT EXISTS {
                    MATCH (code:File)-[:USES|DEFINES]->(s)
                    WHERE code.module = module AND code.fileType = 'JAVA'
                }
                RETURN module,
                       s.name        AS declaredSystem,
                       build.fileName AS buildFile,
                       build.path    AS filePath
                ORDER BY module, declaredSystem
                """)
            .build(),

        // ==============================================================
        // EVIDENCE - why do you think that?
        // ==============================================================

        PreCannedQuery.builder()
            .id("evidence-trail")
            .name("Full Evidence Trail")
            .description("Every individual observation behind every finding, with file, line "
                + "and the source text that triggered it. This is the audit trail.")
            .category("EVIDENCE")
            .cypher("""
                MATCH (f:File)-[:HAS_EVIDENCE]->(e:Evidence)-[:ABOUT]->(s:MessagingSystem)
                RETURN s.name       AS system,
                       e.role       AS role,
                       e.kindLabel  AS provenBy,
                       e.detail     AS detail,
                       f.fileName   AS file,
                       e.lineNumber AS line,
                       e.snippet    AS source,
                       f.path       AS filePath
                ORDER BY system, file, line
                LIMIT 1000
                """)
            .build(),

        PreCannedQuery.builder()
            .id("low-confidence")
            .name("Review Queue: Low Confidence")
            .description("Findings resting on thin evidence. Worth a human glance - either "
                + "they are real and the signature registry should learn the pattern, or "
                + "they are noise and should be dismissed.")
            .category("EVIDENCE")
            .cypher("""
                MATCH (f:File)-[r:USES|DEFINES]->(s:MessagingSystem)
                WHERE r.confidence < 45
                RETURN s.name        AS system,
                       type(r)       AS relationship,
                       r.confidence  AS confidence,
                       f.fileName    AS file,
                       f.fileType    AS fileType,
                       r.topEvidence AS onlyEvidence,
                       f.path        AS filePath
                ORDER BY confidence ASC, system
                """)
            .build(),

        PreCannedQuery.builder()
            .id("evidence-by-kind")
            .name("How Findings Were Proven")
            .description("The distribution of evidence kinds. An estate proven mostly by "
                + "imports is easy to reason about; one proven mostly by string literals "
                + "deserves more scepticism.")
            .category("EVIDENCE")
            .cypher("""
                MATCH (e:Evidence)-[:ABOUT]->(s:MessagingSystem)
                RETURN e.kindLabel AS provenBy,
                       count(*)    AS findings,
                       collect(DISTINCT s.name) AS systems
                ORDER BY findings DESC
                """)
            .build()
    );

    public List<PreCannedQuery> getPreCannedQueries() {
        return QUERIES;
    }

    public Optional<PreCannedQuery> findById(String id) {
        return QUERIES.stream().filter(query -> query.id().equals(id)).findFirst();
    }

    /** Run a curated query by id. */
    public QueryResponse executePreCanned(String id) {
        return findById(id)
            .map(query -> execute(new QueryRequest(query.cypher())))
            .orElseGet(() -> QueryResponse.failure("Unknown query id: " + id));
    }

    /**
     * Run arbitrary Cypher, read-only.
     *
     * <p>Two independent guards. The regex gives a readable error for an obvious mistake;
     * the {@link AccessMode#READ} session is the guarantee - Neo4J itself refuses to
     * execute a write in it, so a clause the regex failed to anticipate still cannot
     * modify the graph.
     */
    public QueryResponse execute(QueryRequest request) {
        String cypher = request.cypher() == null ? "" : request.cypher().trim();
        if (cypher.isEmpty()) {
            return QueryResponse.failure("Query is empty");
        }
        if (WRITE_CLAUSE.matcher(cypher).find()) {
            return QueryResponse.failure(
                "Only read queries are allowed. Remove CREATE, MERGE, SET, DELETE, REMOVE or DROP.");
        }

        long started = System.currentTimeMillis();
        try (Session session = driver.session(
                SessionConfig.builder().withDefaultAccessMode(AccessMode.READ).build())) {

            Result result = session.run(cypher);
            List<String> columns = result.keys();
            List<Map<String, Object>> rows = new ArrayList<>();

            boolean truncated = false;
            while (result.hasNext()) {
                if (rows.size() >= MAX_ROWS) {
                    truncated = true;
                    break;
                }
                Record record = result.next();
                Map<String, Object> row = new LinkedHashMap<>();
                for (String column : columns) {
                    row.put(column, simplify(record.get(column).asObject()));
                }
                rows.add(row);
            }

            if (truncated) {
                log.info("Query returned more than {} rows; result truncated", MAX_ROWS);
            }

            return QueryResponse.builder()
                .success(true)
                .columns(columns)
                .rows(rows)
                .rowCount(rows.size())
                .error(truncated
                    ? "Showing the first " + MAX_ROWS + " rows. Add a LIMIT or narrow the query to see the rest."
                    : null)
                .executionTimeMillis(System.currentTimeMillis() - started)
                .build();

        } catch (Exception e) {
            log.warn("Query failed: {}", e.getMessage());
            return QueryResponse.failure(e.getMessage());
        }
    }

    /**
     * Flatten driver types into things Jackson can serialise.
     *
     * <p>Nodes and relationships arrive as driver objects that would serialise as internal
     * ids and nothing else. Unwrapping them to their properties means a user who writes
     * {@code RETURN f} rather than {@code RETURN f.path} still gets a readable table
     * instead of an empty one.
     */
    private Object simplify(Object value) {
        return switch (value) {
            case null -> null;
            case Node node -> {
                Map<String, Object> properties = new LinkedHashMap<>(node.asMap());
                properties.put("_labels", node.labels());
                yield properties;
            }
            case Relationship relationship -> {
                Map<String, Object> properties = new LinkedHashMap<>(relationship.asMap());
                properties.put("_type", relationship.type());
                yield properties;
            }
            case List<?> list -> list.stream().map(this::simplify).toList();
            case Map<?, ?> map -> {
                Map<String, Object> out = new LinkedHashMap<>();
                map.forEach((key, entry) -> out.put(String.valueOf(key), simplify(entry)));
                yield out;
            }
            default -> value;
        };
    }
}
