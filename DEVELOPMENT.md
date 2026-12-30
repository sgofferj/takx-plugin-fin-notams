# FinNOTAM — Development

Developer, build, test and release notes for the FinNOTAM TAKX plugin. User-facing features,
settings and disclaimers live in [README.md](README.md).

## Requirements

- TAKX 5.9.0 (platform `5.9.0`, kernel `9.29.0`)
- JDK 17 (e.g. `JAVA_HOME=/path/to/jdk-17`) for building
- Gradle wrapper is included (`./gradlew`)

## Build, test and install

```bash
# run unit tests (JUnit 5 + AssertJ + Mockito, offline fixtures)
./gradlew test

# run tests and install plugin.finnotams-<version>.jar into /opt/TAKX/plugins
./gradlew install
```

The build writes `build/libs/plugin.finnotams-<version>.jar` (development builds are versioned
`0.1.2-SNAPSHOT`; `-Prelease -Pfinal` builds the release version from `projectVersion.txt`) and
copies it into `/opt/TAKX/plugins`. The jar contains only the plugin classes and resources; TAKX,
TAK kernel, WorldWind and Jackson are **not** bundled (Jackson is referenced through
`@LibraryDependency`; the jar must not contain `gov/takx/**`, `gov/tak/**`, `gov/nasa/**` or
`com/fasterxml/**`). TAKX is configured via `takxInstallDir` in `build.gradle` (default `/opt/TAKX`).

Restart TAKX after installing the jar. On first start, the disclaimer dialog appears before the map
updates begin; acknowledge it to persist the confirmation and continue.

## Versioning and releases

FinNOTAM uses semantic versioning (`MAJOR.MINOR.PATCH`) stored in
[`projectVersion.txt`](projectVersion.txt); the current version is `0.1.2`. Release builds use
Gradle's `-Prelease -Pfinal` flags (which require a clean git working tree). Bump the version
before committing/releasing (PATCH for fixes, MINOR for backward-compatible
features/settings, MAJOR for breaking changes) and update the README version reference.

After committing and pushing the release version, build and publish a GitHub release with the jar
attached:

```bash
scripts/release.sh
```

The script verifies a clean working tree, runs `./gradlew clean test jar -Prelease -Pfinal`, and
runs `gh release create v<version> build/libs/plugin.finnotams-<version>.jar --generate-notes`. It
requires an authenticated `gh` CLI with permission to create releases in the repository.

Note: `./gradlew install -Prelease` triggers `tagRelease`/jgit and fails without GitHub credentials
(it also creates a local `tag-<version>` tag; delete with `git tag -d tag-<version>` if that
happens). Use `scripts/release.sh` or `./gradlew ... jar -Prelease -Pfinal -Pforce` plus manual
copy.

Tests must pass offline; use JUnit 5 + Mockito + AssertJ only.

## Project layout

```
src/main/java/net/gofferje/takx/finnotams/
  FinNotamsAppPlugin.java   plugin lifecycle, callbacks, VFS setup
  api/                      Sky endpoints + HTTP client (retries, conditional GET)
  model/                    Airspace, zone, NOTAM, settings, snapshot models
  parse/                    Sky envelope, GeoJSON, zone, NOTAM, altitude, coordinate parsers
  geo/                      circle approximation, area, containment, hashes
  format/                   altitude/unit, display labels, UTC/local time, natural table order
  render/                   altitude policy, shape plan builder, reconciler, EDT renderer
  service/                  caches, polling coordinator, active-zone list builder, alert tracker,
                            altitude resolver, settings codec
  ui/                       panel, settings dialog, first-run disclaimer
src/test/                   JUnit 5 tests + live API fixtures
```
