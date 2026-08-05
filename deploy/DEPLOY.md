# Messaging Discovery — deployment bundle

Everything needed to run the app on a VM. **The only prerequisite is Docker** with the
compose plugin — no JDK, no Maven, no Node, and no access to Maven Central or npm.

Whether you also need registry access depends on how the bundle was built. `MANIFEST.txt`
records which of the three flavours you have.

---

## Bundle flavours

Every bundle contains `run.sh`, `docker-compose.yml`, `env.example`, this file and
`MANIFEST.txt`. They differ only in which container images travel with them.

| | Size | `images/` | Needs from the network |
|---|---|---|---|
| **full** | ~510 MB | backend, frontend, Neo4J | nothing — works air-gapped |
| **slim** | ~225 MB | backend, frontend | Docker Hub, for Neo4J |
| **registry** | a few KB | *(absent)* | your registry **and** Docker Hub |

Neo4J is 288 MB of a full bundle, which is the whole difference between full and slim.

`run.sh` works out which one it has from what is on disk, so there is no flag to remember:

- an `images/` archive is loaded with `docker load`
- if Neo4J is not among the loaded images, it is pulled before the stack starts
- no `images/` directory at all means everything is pulled via `docker compose pull`

Either way this happens once. `run.sh` checks whether the images are already present and
skips straight to starting on subsequent runs.

**Registry bundles need Docker Hub too.** The compose file pins `neo4j:5.15-community`
directly rather than through `IMAGE_PREFIX`, so only the backend and frontend come from
your registry. If the host can reach your registry but not Docker Hub, either mirror the
Neo4J image into your registry and edit `docker-compose.yml`, or use a full bundle.

### Building them

From a checkout of the source, not from this bundle:

```bash
./scripts/package.sh                        # full — the default
./scripts/package.sh --slim                 # omit Neo4J
./scripts/package.sh --registry ghcr.io/me  # push images, ship config only
```

Registry mode pushes `<registry>/messaging-discovery-backend` and `-frontend`, then writes
the matching `IMAGE_PREFIX` into the bundle's `env.example` so the target resolves them
without being told. It is the right mode for repeat deploys: layers dedupe, so an upgrade
transfers only what actually changed rather than half a gigabyte every time.

Choosing between them:

- **air-gapped target** → full
- **target can reach Docker Hub** → slim
- **you run a registry, and deploy often** → registry

---

## Install

```bash
tar xzf msg-discovery-<version>.tar.gz
cd msg-discovery-<version>

./run.sh                 # writes .env from env.example, then stops and tells you to edit it
$EDITOR .env             # set SCAN_PATH to the code you want to scan
./run.sh                 # loads the images (~1 min) and starts the stack
```

When it comes up it prints the URL. Browse to it, go to **Scan**, and enter a path *as the
backend sees it*: `SCAN_PATH` is mounted at `/src`, so `$SCAN_PATH/my-app` is `/src/my-app`.

---

## The one setting you must change

```bash
SCAN_PATH=/srv/src
```

A directory **on the VM** containing the code to analyse. It is mounted **read-only** — this
tool only ever reads the code it audits.

`run.sh` refuses to start if the path does not exist. That check exists because Docker
would otherwise create an empty directory for a missing bind mount and hand you a scan
that finds nothing, which looks like a broken detector rather than a typo.

---

## Ports and exposure

| | Default | Bound to |
|---|---|---|
| UI | `3002` | `0.0.0.0` — reachable from your laptop |
| Backend API | `9091` | `127.0.0.1` — loopback only |
| Neo4J browser / bolt | `7475` / `7688` | `127.0.0.1` — loopback only |

Only the UI needs to be reachable; it proxies `/api` to the backend over the internal
compose network. The database and API stay on loopback deliberately — **Neo4J ships with
authentication disabled**, which is safe while nothing outside the host can reach it and
decidedly not safe otherwise.

**If the VM is on an untrusted network**, keep everything private and tunnel instead:

```bash
# in .env
FRONTEND_BIND=127.0.0.1
```
```bash
# from your laptop
ssh -L 3002:localhost:3002 you@vm
# then browse http://localhost:3002
```

If you do expose it, set a real Neo4J password in `.env`:

```bash
NEO4J_AUTH=neo4j/choose-a-strong-password
NEO4J_USERNAME=neo4j
NEO4J_PASSWORD=choose-a-strong-password
```

Set `PUBLIC_URL` to however you actually reach the app; it only affects Swagger's
"Try it out" button, which otherwise points at the reader's own machine.

---

## Running it

```bash
./run.sh            # start (loads images first time)
./run.sh status     # container health
./run.sh logs       # follow logs
./run.sh stop       # stop
./run.sh restart    # restart
./run.sh destroy    # stop and delete the scanned graph
```

The stack is `restart: unless-stopped`, so it comes back on reboot once Docker does.

---

## Sizing

Defaults suit a 4 GB VM. Scanning is CPU-bound (AST parsing); the graph itself is small.

For a large monorepo, raise Neo4J's memory in `.env`:

```bash
NEO4J_HEAP_MAX=4G
NEO4J_PAGECACHE=2G
```

Page cache matters more than heap here — the graph fits in memory and every query is a
traversal. The backend sizes its own heap from the container limit
(`-XX:MaxRAMPercentage=75`), so it adapts without configuration.

---

## Upgrading

Bundles are self-contained and versioned, so a new one does not disturb the old:

```bash
tar xzf msg-discovery-<new>.tar.gz
cp msg-discovery-<old>/.env msg-discovery-<new>/.env
cd msg-discovery-<old> && ./run.sh stop
cd ../msg-discovery-<new> && ./run.sh
```

The Neo4J volume is named and survives, so previous scans are still there. Re-scan to pick
up detector improvements — scanning is idempotent and clears the old results for that path.

Container names are derived from the bundle directory rather than fixed, so the old and new
stacks can genuinely sit side by side — only the published ports collide, and those are
configurable in `.env`.

---

## Troubleshooting

**`Cannot talk to the Docker daemon`** — the daemon is not running, or your user is not in
the `docker` group (`sudo usermod -aG docker $USER`, then log out and back in).

**`SCAN_PATH does not exist`** — the path must exist on the VM, not on your laptop.

**`Pull failed. This bundle needs registry access`** — a registry bundle on a host that
cannot reach the registry. Check the network and `docker login`, or ask for a full bundle.

**`Could not pull neo4j:5.15-community`** — a slim bundle on a host without Docker Hub
access. A full bundle carries Neo4J and needs no network at all.

**UI loads but everything is empty** — nothing has been scanned yet. Go to **Scan** and
enter `/src/<project>`.

**`NEO4J DOWN` in the header** — `./run.sh logs` and look at the neo4j container. Most
often it is memory: lower `NEO4J_HEAP_MAX` on a small VM.

**Scan finds nothing** — check the path you entered starts with `/src`, and that
`SCAN_PATH` on the host actually contains the source (not, say, a directory of jars).

**Port already in use** — change `FRONTEND_PORT` in `.env`. The development stack on a
workstation uses these same ports.
