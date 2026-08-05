#!/usr/bin/env bash
#
# Messaging Discovery — deployment runner
# ======================================
# Ships inside the bundle. Loads the images on first run, then drives the stack.
#
#   ./run.sh            load images if needed, then start
#   ./run.sh start      start (assumes images already loaded)
#   ./run.sh stop       stop
#   ./run.sh restart    restart
#   ./run.sh logs       follow logs
#   ./run.sh status     show container health
#   ./run.sh load       load the images only
#   ./run.sh destroy    stop and delete the graph volume

set -euo pipefail

cd "$(dirname "$0")"

BOLD=$'\033[1m'; DIM=$'\033[2m'; RED=$'\033[31m'; GREEN=$'\033[32m'; YELLOW=$'\033[33m'; OFF=$'\033[0m'
say()  { printf '%s==>%s %s\n' "$BOLD" "$OFF" "$*"; }
warn() { printf '%s==>%s %s\n' "$YELLOW" "$OFF" "$*"; }
die()  { printf '%s==>%s %s\n' "$RED" "$OFF" "$*" >&2; exit 1; }

# ---------------------------------------------------------------- prerequisites

# `docker compose` (v2 plugin) and `docker-compose` (v1 standalone) take the same
# arguments here, so support whichever the box happens to have.
if docker compose version >/dev/null 2>&1; then
  DC=(docker compose)
elif command -v docker-compose >/dev/null 2>&1; then
  DC=(docker-compose)
else
  die "Docker Compose not found. Install Docker Engine with the compose plugin."
fi

docker info >/dev/null 2>&1 || die "Cannot talk to the Docker daemon. Is it running, and is your user in the 'docker' group?"

# Kept in step with docker-compose.yml; slim bundles pull this rather than shipping it.
NEO4J_IMAGE=neo4j:5.15-community

# ---------------------------------------------------------------- config

if [[ ! -f .env ]]; then
  cp env.example .env
  warn "Created .env from env.example."
  warn "Edit it and set SCAN_PATH to the code you want to scan, then run this again."
  exit 1
fi

# shellcheck disable=SC1091
set -a; source ./.env; set +a

[[ -n "${SCAN_PATH:-}" ]] || die "SCAN_PATH is not set in .env"
# Compose would create a directory for a missing bind-mount source and silently give
# you an empty scan, which looks like a broken detector rather than a config mistake.
[[ -d "$SCAN_PATH" ]] || die "SCAN_PATH does not exist on this machine: $SCAN_PATH"

# ---------------------------------------------------------------- commands

# The bundle arrives in one of three shapes, and which one is knowable from what is
# on disk rather than from a flag the operator has to remember:
#   full     images/ archive containing app images + Neo4J   -> load, no network needed
#   slim     images/ archive containing app images only      -> load, then pull Neo4J
#   registry no images/ directory at all                     -> pull everything
load_images() {
  local archive=images/messaging-discovery-images.tar.gz

  if [[ ! -f "$archive" ]]; then
    say "No image archive in this bundle — pulling from the registry…"
    "${DC[@]}" pull || die "Pull failed. This bundle needs registry access; check network and 'docker login'."
    say "Images pulled."
    return
  fi

  say "Loading images (this takes a minute the first time)…"
  gunzip -c "$archive" | docker load
  say "Images loaded."

  # Slim bundles leave Neo4J out to save ~288 MB; fetch it now rather than letting
  # `up` fail later with a message about a missing image.
  if ! docker image inspect "$NEO4J_IMAGE" >/dev/null 2>&1; then
    say "Neo4J is not in this bundle — pulling $NEO4J_IMAGE…"
    docker pull "$NEO4J_IMAGE" \
      || die "Could not pull $NEO4J_IMAGE. A slim bundle needs Docker Hub access; use a full bundle for an air-gapped host."
  fi
}

# Health of one service, via compose so it is independent of container naming.
health_of() {
  local id
  id=$("${DC[@]}" ps -q "$1" 2>/dev/null | head -1)
  [[ -n "$id" ]] || { echo starting; return; }
  docker inspect "$id" --format '{{if .State.Health}}{{.State.Health.Status}}{{else}}{{.State.Status}}{{end}}' 2>/dev/null || echo starting
}

images_present() {
  docker image inspect \
    "${IMAGE_PREFIX:-messaging-discovery}-backend:${VERSION:-latest}" \
    "${IMAGE_PREFIX:-messaging-discovery}-frontend:${VERSION:-latest}" \
    >/dev/null 2>&1
}

start() {
  images_present || load_images
  say "Starting…"
  "${DC[@]}" up -d
  say "Waiting for health…"
  local i backend frontend
  for i in $(seq 1 60); do
    # Ask compose rather than inspecting fixed container names: names are derived from
    # the project, so this keeps working when several bundles share a host.
    backend=$(health_of backend)
    frontend=$(health_of frontend)
    if [[ "$backend" == healthy && "$frontend" == healthy ]]; then
      # Both URLs are derived from the port actually published, not from PUBLIC_URL —
      # PUBLIC_URL only exists to fix up Swagger's "Try it out" target, and printing it
      # here would advertise the wrong port whenever the two disagree.
      local host base
      host=$(hostname -I 2>/dev/null | awk '{print $1}')
      base="http://${host:-localhost}:${FRONTEND_PORT:-3002}"
      printf '%s==>%s %sReady.%s\n' "$BOLD" "$OFF" "$GREEN" "$OFF"
      printf '    UI       %s\n' "$base"
      printf '    Swagger  %s/swagger-ui.html\n' "$base"
      if [[ "${PUBLIC_URL:-}" != "$base" ]]; then
        printf '    %sPUBLIC_URL in .env is %s — set it to %s so Swagger'"'"'s "Try it out" works.%s\n' \
          "$DIM" "${PUBLIC_URL:-unset}" "$base" "$OFF"
      fi
      printf '    %sScan path %s is mounted at /src — enter /src/<project> in the UI.%s\n' "$DIM" "$SCAN_PATH" "$OFF"
      return 0
    fi
    sleep 5
  done
  warn "Still not healthy after 5 minutes. Check: ./run.sh logs"
  "${DC[@]}" ps
  return 1
}

case "${1:-start}" in
  start|"")  start ;;
  load)      load_images ;;
  stop)      say "Stopping…";  "${DC[@]}" down ;;
  restart)   say "Restarting…"; "${DC[@]}" down; start ;;
  logs)      "${DC[@]}" logs -f --tail=200 ;;
  status)    "${DC[@]}" ps ;;
  destroy)
    read -rp "This deletes the scanned graph. Type 'yes' to continue: " confirm
    [[ "$confirm" == yes ]] || die "Aborted."
    "${DC[@]}" down -v
    say "Stack and graph volume removed."
    ;;
  *) die "Unknown command: $1  (start|stop|restart|logs|status|load|destroy)" ;;
esac
