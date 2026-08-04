#!/usr/bin/env bash
#
# Messaging Discovery — build a deployment bundle
# ==============================================
# Produces a single tarball you can scp to a VM and run there.
#
#   ./scripts/package.sh                 docker bundle (default)
#   ./scripts/package.sh --java 25       build the images on JDK 25
#   ./scripts/package.sh --version 1.2   tag the images and name the bundle
#   ./scripts/package.sh --skip-build    reuse images already in the local daemon
#
# Why ship images rather than source: the target VM then needs nothing but Docker.
# No JDK, no Maven, no Node, no network access to Maven Central or npm — which is
# usually the difference between a five-minute deployment and an afternoon.

set -euo pipefail

cd "$(dirname "$0")/.."
ROOT=$(pwd)

BOLD=$'\033[1m'; DIM=$'\033[2m'; RED=$'\033[31m'; OFF=$'\033[0m'
say() { printf '%s==>%s %s\n' "$BOLD" "$OFF" "$*"; }
die() { printf '%s==>%s %s\n' "$RED" "$OFF" "$*" >&2; exit 1; }

JAVA_VERSION=21
VERSION=$(date +%Y%m%d-%H%M)
SKIP_BUILD=0
IMAGE_PREFIX=messaging-discovery
NEO4J_IMAGE=neo4j:5.15-community

while [[ $# -gt 0 ]]; do
  case "$1" in
    --java)       JAVA_VERSION="$2"; shift 2 ;;
    --version)    VERSION="$2";      shift 2 ;;
    --skip-build) SKIP_BUILD=1;      shift ;;
    -h|--help)    sed -n '2,20p' "$0"; exit 0 ;;
    *) die "Unknown option: $1" ;;
  esac
done

BUNDLE="msg-discovery-${VERSION}"
OUT="$ROOT/dist/$BUNDLE"

command -v docker >/dev/null || die "docker not found"
docker info >/dev/null 2>&1 || die "Cannot talk to the Docker daemon."

# ---------------------------------------------------------------- build

if [[ $SKIP_BUILD -eq 0 ]]; then
  say "Building images (JDK $JAVA_VERSION)…"
  # The backend image runs the test suite as part of its build, so a detector
  # regression fails here rather than shipping.
  docker build \
    --build-arg "JAVA_VERSION=$JAVA_VERSION" \
    -f msg-discovery-backend/Dockerfile \
    -t "${IMAGE_PREFIX}-backend:${VERSION}" \
    -t "${IMAGE_PREFIX}-backend:latest" \
    "$ROOT"

  docker build \
    -f msg-discovery-frontend/Dockerfile \
    -t "${IMAGE_PREFIX}-frontend:${VERSION}" \
    -t "${IMAGE_PREFIX}-frontend:latest" \
    "$ROOT/msg-discovery-frontend"
else
  say "Skipping build, using images already in the daemon."
fi

# Neo4J is pulled rather than built, but it has to travel with the bundle too —
# the whole point is that the VM needs no registry access.
say "Ensuring $NEO4J_IMAGE is present locally…"
docker image inspect "$NEO4J_IMAGE" >/dev/null 2>&1 || docker pull "$NEO4J_IMAGE"

# ---------------------------------------------------------------- assemble

say "Assembling $BUNDLE…"
rm -rf "$OUT"
mkdir -p "$OUT/images"

cp deploy/docker-compose.yml "$OUT/docker-compose.yml"
cp deploy/env.example        "$OUT/env.example"
cp deploy/run.sh             "$OUT/run.sh"
cp deploy/DEPLOY.md          "$OUT/README.md"
chmod +x "$OUT/run.sh"

# Pin the version the compose file resolves, so the bundle is self-describing and
# two bundles on the same host cannot collide over the :latest tag.
{
  echo "VERSION=$VERSION"
  echo "IMAGE_PREFIX=$IMAGE_PREFIX"
} >> "$OUT/env.example"

say "Exporting images…"
docker save \
  "${IMAGE_PREFIX}-backend:${VERSION}" \
  "${IMAGE_PREFIX}-frontend:${VERSION}" \
  "$NEO4J_IMAGE" \
  | gzip -1 > "$OUT/images/messaging-discovery-images.tar.gz"

cat > "$OUT/MANIFEST.txt" <<EOF
Messaging Discovery deployment bundle
=====================================
version        : $VERSION
built          : $(date -Is)
built on       : $(hostname)
backend JDK    : $JAVA_VERSION
images         : ${IMAGE_PREFIX}-backend:${VERSION}
                 ${IMAGE_PREFIX}-frontend:${VERSION}
                 ${NEO4J_IMAGE}

Requires on the target host: Docker Engine with the compose plugin. Nothing else —
no JDK, no Maven, no Node, no registry access.

Quick start:
  tar xzf ${BUNDLE}.tar.gz && cd ${BUNDLE}
  ./run.sh                # writes .env, then tells you to edit it
  \$EDITOR .env            # set SCAN_PATH
  ./run.sh                # loads images and starts
EOF

say "Compressing…"
tar czf "$ROOT/dist/${BUNDLE}.tar.gz" -C "$ROOT/dist" "$BUNDLE"
rm -rf "$OUT"

SIZE=$(du -h "$ROOT/dist/${BUNDLE}.tar.gz" | cut -f1)
say "Done."
printf '\n    %s%s%s  (%s)\n\n' "$BOLD" "dist/${BUNDLE}.tar.gz" "$OFF" "$SIZE"
printf '    %sscp dist/%s.tar.gz you@vm:~/%s\n' "$DIM" "$BUNDLE" "$OFF"
printf '    %sssh you@vm "tar xzf %s.tar.gz && cd %s && ./run.sh"%s\n\n' "$DIM" "$BUNDLE" "$BUNDLE" "$OFF"
