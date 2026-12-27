#!/usr/bin/env bash
# Build the final FinNOTAM jar and publish a GitHub release with the jar attached.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT"

if [[ ! -f projectVersion.txt ]]; then
    echo "error: projectVersion.txt not found" >&2
    exit 1
fi
VERSION="$(tr -d '[:space:]' < projectVersion.txt)"
if [[ -z "$VERSION" ]]; then
    echo "error: projectVersion.txt is empty" >&2
    exit 1
fi
TAG="v${VERSION}"

command -v gh >/dev/null 2>&1 || { echo "error: GitHub CLI (gh) is required" >&2; exit 1; }
gh auth status >/dev/null 2>&1 || { echo "error: gh is not authenticated" >&2; exit 1; }
git remote get-url origin >/dev/null 2>&1 || { echo "error: git remote 'origin' is not configured" >&2; exit 1; }

if [[ -n "$(git status --porcelain)" ]]; then
    echo "error: working tree is not clean; commit and push before releasing" >&2
    git status --short >&2
    exit 1
fi

if gh release view "$TAG" >/dev/null 2>&1; then
    echo "error: GitHub release $TAG already exists" >&2
    exit 1
fi
if git rev-parse -q --verify "refs/tags/$TAG" >/dev/null 2>&1; then
    echo "error: local tag $TAG already exists" >&2
    exit 1
fi

echo "Building FinNOTAM $VERSION release..."
./gradlew clean test jar -Prelease -Pfinal --console=plain

JAR="build/libs/plugin.finnotams-${VERSION}.jar"
if [[ ! -f "$JAR" ]]; then
    echo "error: expected release jar not found: $JAR" >&2
    ls -l build/libs >&2 || true
    exit 1
fi

echo "Creating GitHub release $TAG with $JAR..."
gh release create "$TAG" "$JAR" --target main --title "FinNOTAM ${TAG}" --generate-notes
echo "Published release $TAG"
