:# Messaging Discovery

Reads a Java codebase and works out **which messaging systems it depends on, which files
define them, which files use them, and what home-grown wrappers sit in between** — then
stores the whole picture as a Neo4J graph you can query.

Built as a sibling to the Constants Catalog: same shape (Maven multi-module, Neo4J,
Spring Boot, React), aimed at a different question.

---

## The problem it solves

Grep a fifteen-year-old estate for `activemq` and you will find a dozen files. That number
is wrong, and it is wrong in the direction that hurts.

The other four hundred files that depend on ActiveMQ reach it through
`MessageBus`, `QueueHelper`, or `JmsGatewaySupport` — in-house classes written in 2009 to
"keep the JMS details in one place". Application code calls `publish()` and has genuinely
no idea what is underneath. No text search connects those files to the broker, because
they never mention it.

This tool finds the wrapper, then attributes every one of its callers to the broker
underneath. That single edge is the difference between a migration estimate of "a dozen
files" and the truth.

```
OrderService.java  ──USES──▶  MessageBus  ──WRAPS──▶  ActiveMQ
   (never says "activemq" anywhere)
```

---

## What it recognises

| System | How it is found |
|---|---|
| **ActiveMQ** (Classic & Artemis) | `org.apache.activemq` imports, `ActiveMQConnectionFactory`, `failover:`/`vm://`/`tcp://…:61616`, `spring.activemq.*` |
| **Kafka** | `org.apache.kafka`, `KafkaTemplate`, `@KafkaListener`, `bootstrap.servers`, `:9092` |
| **JBossMQ / JBoss Messaging / HornetQ** | `org.jboss.mq`, the `Spy*` client classes, `jnp://…:1099`, `org.jnp.interfaces.NamingContextFactory` |
| **RabbitMQ** | `com.rabbitmq`, `RabbitTemplate`, `@RabbitListener`, `amqp://`, `:5672` |
| **IBM MQ** | `com.ibm.mq`, `MQQueueConnectionFactory`, `MQQueueManager`, `:1414` |
| **Generic JMS** | `javax.jms` / `jakarta.jms` only — real messaging, broker chosen at deploy time by JNDI |
| **Home-Grown** | In-house classes that hide any of the above behind a local API |

Adding another (Pulsar, Solace, ZeroMQ) means one entry in
[`SignatureRegistry`](msg-discovery-core/src/main/java/com/boeing/msgdiscovery/signature/SignatureRegistry.java) —
signatures are data, and no detector code changes.

### It reads more than Java

Half the answer to "which broker does this actually talk to?" is never in the source:

- **`.properties` / `.yml` / `.xml`** — broker URLs, bootstrap servers, JNDI providers,
  Spring XML bean declarations
- **`pom.xml` / `build.gradle`** — messaging client dependencies, which is how you find a
  module that declares `activemq-client` and appears to use nothing

---

## Quick start

```bash
cp .env.example .env         # set HOST_SRC_PATH to your source tree
docker compose up -d --build
```

That is the whole thing. **You do not need `npm run dev`** — the frontend is compiled into
an nginx image and served by the `frontend` container.

| | |
|---|---|
| UI | http://localhost:3002 |
| API | http://localhost:9091 |
| Swagger | http://localhost:9091/swagger-ui.html |
| Neo4J browser | http://localhost:7475 |

Ports are offset from the Constants Catalog stack so both can run at once.

Open the UI → **Scan** → enter a path **as the backend sees it**. Your source tree is
mounted at `/src`, so `~/src/my-app` on the host is `/src/my-app` here.

### Working on the frontend

Only when you want hot reload. Stop the frontend container first — otherwise Vite finds
3002 taken, **silently falls back to 3003**, and you end up editing code while looking at
the stale container build on 3002:

```bash
docker compose stop frontend        # free port 3002
cd msg-discovery-frontend
npm install                         # first time only
npm run dev                         # http://localhost:3002, hot reload
```

Vite proxies `/api` to the backend container on `:9091`, so Neo4J and the backend keep
running in Docker. Point it elsewhere with `VITE_API_TARGET=http://host:port npm run dev`.

To go back:

```bash
docker compose start frontend
```

### Working on the backend

```bash
docker compose stop backend
mvn -pl msg-discovery-backend -am spring-boot:run     # needs Neo4J on 7688
```

The container publishes a debug port on `5006` if you would rather attach to it than run
it locally.

---

## What you get

### Overview
Per-system cards showing files that define it, files that use it, and — the number that
matters on a migration — **how much of the usage is insulated behind an in-house wrapper**.
Systems with no findings are shown at zero on purpose: "no RabbitMQ anywhere" is a
conclusion, not a gap in the data.

### Queries
Twenty curated questions, grouped by what you are trying to do. Each shows its Cypher in
the editor when selected, so the set doubles as a worked tutorial — most people arrive
unable to write Cypher and leave able to modify it.

- **Inventory** — systems overview, definition sites, who uses what, systems by module
- **Wrappers** — home-grown wrappers, blast radius, **hidden dependencies**,
  **leaky abstractions**, wrappers hiding more than one system
- **Destinations** — all queues & topics, shared destinations, destinations by file
- **Migration** — legacy JBossMQ footprint, hardcoded broker endpoints, multi-system
  files, vendor-neutral JMS with no broker identified, declared-but-never-used clients
- **Evidence** — full audit trail, low-confidence review queue, how findings were proven

The two worth running first:

- **Hidden Dependencies** — files that depend on a broker without ever naming it
- **Leaky Abstractions** — files that use a wrapper *and* go around it to the vendor API.
  Each one is a place the abstraction failed, and a file a broker swap would break.

### Topology
Force-directed view of modules, wrappers and brokers. Dashed green edges mark a dependency
that runs through a wrapper — the ones a broker change would leave untouched.

### Report
A document you can hand to a developer. For every system: the files that **define** it and
the files that **use** it, with the detail needed to act without reopening the tool —
module, fully qualified name, whether access is direct or via a wrapper, the queues and
topics named, and the line numbers behind each finding.

It ends with the part people act on: files that bypass their own wrapper, hardcoded broker
endpoints, and files touching more than one system.

Filter by system (`Kafka`, `ActiveMQ`, `Home-Grown`, …), set a minimum confidence, and
toggle line-level evidence. Then **copy as Markdown**, **download `.md`**, or **print to
PDF** — printing forces the light palette regardless of the active theme, so a dark theme
never lands on paper.

```bash
# Same report from the API
curl 'localhost:9091/api/report?systems=KAFKA,ACTIVEMQ,HOME_GROWN'          # JSON
curl 'localhost:9091/api/report/markdown?systems=KAFKA,ACTIVEMQ' -O -J      # Markdown
```

### Themes
Three, switchable from the header and remembered per browser:

- **Signal Ops** — deep indigo, violet primary (default)
- **British Racing Green** — deep BRG with brass and cream
- **Drafting Table** — light, for projectors and bright rooms

Every colour resolves through a CSS custom property, so switching repaints the whole app —
tables, charts and the SVG topology graph — with no re-render. Adding a fourth theme is one
block in [`index.css`](msg-discovery-frontend/src/index.css) and one entry in
[`themes.ts`](msg-discovery-frontend/src/theme/themes.ts).

---

## From the command line

[`scripts/msgdisco`](scripts/msgdisco) does the scan-and-report loop without the UI, which
is what you want for a batch of repositories or a scheduled re-scan.

```bash
./scripts/msgdisco status                                  # is the stack up
./scripts/msgdisco scan ~/src/my-app                       # scan, print a summary
./scripts/msgdisco scan ~/src/my-app --stream              # same, with live progress
./scripts/msgdisco report -o report.md                     # Markdown to a file
./scripts/msgdisco report --systems KAFKA,ACTIVEMQ -o k.md
./scripts/msgdisco report --json --min-confidence 45       # JSON to stdout
./scripts/msgdisco clear ~/src/my-app                      # drop one project
```

**Paths are given as you see them on this host.** `~/src/my-app` is translated to
`/src/my-app` using `HOST_SRC_PATH` from `.env`, so you never have to hold the bind mount
in your head — pass a path the container cannot see and it says so, rather than failing
mid-scan. A path already starting with `/src` is passed through untouched.

It drives the REST API rather than scanning locally. That is the point: the report is
assembled with Cypher against the graph, so the CLI, the UI and the query console cannot
disagree about a number. The stack has to be up (`docker compose up -d`); point the CLI at
a different one with `MSGDISCO_API=http://host:port`.

Scanning several repositories in one go is then a loop:

```bash
for repo in ~/src/*/; do ./scripts/msgdisco scan "$repo"; done
./scripts/msgdisco report -o estate-report.md
```

Every project stays in the graph until cleared, so the final report covers the whole
estate rather than the last repository scanned.

---

## The graph

```cypher
(:Project)-[:CONTAINS]->(:File)

(:File)-[:DEFINES {confidence, evidenceCount, topEvidence}]->(:MessagingSystem)
(:File)-[:USES    {confidence, evidenceCount, viaWrapper}  ]->(:MessagingSystem)

(:File)-[:DECLARES]->(:Wrapper)-[:WRAPS]->(:MessagingSystem)
(:File)-[:USES_WRAPPER {callCount, firstLine}]->(:Wrapper)

(:File)-[:REFERENCES {refCount, firstLine}]->(:Destination)-[:ON]->(:MessagingSystem)
(:File)-[:HAS_EVIDENCE]->(:Evidence)-[:ABOUT]->(:MessagingSystem)
```

System ids: `ACTIVEMQ` `KAFKA` `JBOSSMQ` `RABBITMQ` `IBMMQ` `JMS_GENERIC` `HOME_GROWN`

**`viaWrapper`** is the property to know. It marks a file that reaches the broker *only*
through an in-house abstraction — so it would survive a broker swap untouched.

```cypher
// Everything a Kafka migration would have to touch by hand
MATCH (f:File)-[r:USES|DEFINES]->(:MessagingSystem {id:'KAFKA'})
WHERE r.viaWrapper = false
RETURN f.path, f.module, type(r), r.confidence
ORDER BY r.confidence DESC
```

---

## How detection works

**Two passes over the tree, one parse per file.**

Pass one reads every file and records what it sees, including an index of every name each
file references. Pass two identifies the in-house wrappers — which cannot be done earlier,
since a wrapper is defined partly by what its own file contains — and attributes their call
sites from that index. No file is read twice.

**Attribution is conservative on purpose.** A simple type name resolves in three steps:

1. an explicit import binds it outright (`import javax.jms.Queue`)
2. the name is distinctive enough to stand alone (`ActiveMQConnectionFactory`)
3. the name is generic (`Connection`, `Session`, `Message`, `Queue`) and several systems
   claim it — attributed only when exactly one of those systems is imported in that file.
   Two claimants and no tiebreak means **we record nothing**.

Step three is where these tools lose people's trust. Report once that the invoice printer
uses IBM MQ because it has a class called `Message`, and the whole output stops being
believed. The test fixtures include a control file full of messaging-sounding names that
has nothing to do with messaging; if it ever shows up in results, the rules have a bug.

**Weak signals need corroboration.** A bare `send()` call or the word "kafka" in a log
string is held back unless the file is already independently implicated in that system.

**Every finding keeps its receipts.** Each observation is an `(:Evidence)` node with file,
line, kind and the source text that triggered it. Confidence counts each *kind* of evidence
once — twenty `send()` calls are one fact about a file, not twenty — with a small capped
bonus for repetition.

---

## Deploying to a VM

`scripts/package.sh` builds a single tarball you can `scp` anywhere. **The target host
needs only Docker** — no JDK, no Maven, no Node, and no access to Maven Central, npm or
Docker Hub, because all three images travel inside the bundle.

```bash
./scripts/package.sh                  # -> dist/msg-discovery-<version>.tar.gz  (~500 MB)
./scripts/package.sh --java 25        # build the backend image on JDK 25
./scripts/package.sh --version 1.0    # tag the images and name the bundle
```

Then:

```bash
scp dist/msg-discovery-<version>.tar.gz you@vm:~/
ssh you@vm
tar xzf msg-discovery-<version>.tar.gz && cd msg-discovery-<version>

./run.sh              # writes .env, then stops and tells you to edit it
$EDITOR .env          # set SCAN_PATH to the code you want to scan on the VM
./run.sh              # loads images and starts; prints the URL when healthy
```

Only the UI port is published to the network. The backend API and Neo4J bind to loopback,
because Neo4J ships with authentication off — fine while nothing outside the host can reach
it, and not fine otherwise. For an untrusted network, set `FRONTEND_BIND=127.0.0.1` and use
an SSH tunnel.

`run.sh` also handles `stop`, `restart`, `logs`, `status` and `destroy`. Full instructions,
sizing and troubleshooting ship inside the bundle as `README.md` (source:
[`deploy/DEPLOY.md`](deploy/DEPLOY.md)).

---

## Layout

```
messaging-discovery/
├── msg-discovery-core/        # detection engine — no Spring, no HTTP, no Neo4J
│   ├── model/                 # MessagingSystem, evidence, wrappers, destinations
│   ├── signature/             # SignatureRegistry — the knowledge base
│   ├── parser/                # JavaParser AST detector, config & build scanners
│   ├── wrapper/               # wrapper detection and call-site resolution
│   └── scanner/               # two-pass orchestration
├── msg-discovery-backend/     # Spring Boot: scan, query, stats, files, report
├── msg-discovery-frontend/    # React + Vite + Tailwind
├── deploy/                    # what goes inside a deployment bundle
└── scripts/
    ├── msgdisco               # CLI: scan and report against the running stack
    └── package.sh             # builds dist/msg-discovery-<version>.tar.gz
```

The core module has no framework dependencies and produces plain records, so it can be
driven from a test, a CLI, or a build plugin without dragging Spring along.

---

## Building

Requires **JDK 21+** and Maven 3.9+. Targets Java 21 by default.

```bash
mvn clean verify                        # works on any JDK 21 or newer
```

### Building for Java 25

Nothing in this codebase uses a language feature or API newer than 21, so 21 is the
default — it is the lowest JDK the source needs and the one most likely to be installed.
Java 25 is a one-flag opt-in, and both are verified against a full build, all tests, and
the running stack:

```bash
mvn -Djava.version=25 clean verify         # local build
JAVA_VERSION=25 docker compose up -d --build   # whole stack
```

or put `JAVA_VERSION=25` in `.env`. The Dockerfile takes the same value as a build arg and
uses it for both the builder and the runtime image, so the two never drift apart.

`<release>` is used rather than `source`/`target`, so the compiler actively rejects any API
newer than the target — which is what keeps the 21 compatibility claim honest rather than
aspirational.

> Lombok is declared through `<annotationProcessorPaths>` rather than left on the
> classpath. From JDK 23 javac no longer runs processors it merely finds there, and
> without the explicit path `@Slf4j` silently stops generating loggers.

Frontend:

```bash
cd msg-discovery-frontend
npm install
npm run dev        # http://localhost:3002, proxies /api to :9091
```

---

## Tuning detection

Everything is in
[`SignatureRegistry`](msg-discovery-core/src/main/java/com/boeing/msgdiscovery/signature/SignatureRegistry.java):
package prefixes, type names, annotations, broker-URL patterns, config keys and build
coordinates. If your estate uses an in-house broker on a non-standard port, add the port
pattern there and it is picked up everywhere.

Wrapper detection is scored in
[`WrapperDetector`](msg-discovery-core/src/main/java/com/boeing/msgdiscovery/wrapper/WrapperDetector.java).
A type qualifies when it is declared in the scanned project, shows messaging evidence
inside it, and exposes a messaging-shaped API. Naming conventions contribute but never
decide alone: `MessageFormatter` is not a wrapper, and a class called `Dispatcher` holding
a `Session` field is one regardless of what it is called.

If a scan reports too much or too little, start with the **Review Queue: Low Confidence**
query — it lists exactly the findings resting on thin evidence.

---

## Security notes

- Both query paths are read-only: writes are rejected by pattern *and* the Neo4J session
  itself runs in `AccessMode.READ`, so a clause the pattern missed still cannot modify
  anything.
- The file viewer normalises a path **before** checking it against the allowed roots.
  Checking first would let `/src/../etc/passwd` through a prefix test. Roots are set by
  `FILES_ALLOWED_ROOTS`.
- Source trees are mounted **read-only**. This tool only ever reads the code it audits.
