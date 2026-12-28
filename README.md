# FinNOTAM — TAKX plugin

FinNOTAM (`net.gofferje.takx.finnotams` / type `FinNOTAM`) is a TAKX 5.9.0 app plugin that displays
Finnish airspace (static zones), active temporary airspace (AUP/UUP, NOTAM-activated zones and AIP SUP
temporary zones) and EFIN NOTAMs on the TAKX 3D map.

---

> ## ⚠️ IMPORTANT — INFORMATIVE ONLY
>
> **NOT AFFILIATED WITH THE FINNISH AIR TRAFFIC CONTROL (ANS FINLAND), FINTRAFFIC OR TRAFICOM.**
>
> FinNOTAM is a private open source project and is in no way affiliated with, endorsed by or
> connected to the Finnish Air Traffic Control (ANS Finland), Fintraffic or Traficom, or the
> Finnish Defence Forces.
>
> **This plugin is for situational awareness only. It is NOT for operational flight planning,
> navigation, drone operations or any safety-critical decision.**
>
> - **Unofficial API.** FinNOTAM is an unofficial client of the Fintraffic Sky web API
>   (`api.sky.fintraffic.fi`). The API is undocumented and provided without any SLA; it is not
>   an official Fintraffic/Traficom service.
> - **Data may be delayed, incomplete or wrong.** Always verify against the official sources:
>   - AIS Finland PIB / NOTAM — <https://www.ais.fi>
>   - AUP/UUP (airspace use plan) — <https://www.ais.fi/en/airspace-use-plan-aup>
>   - Traficom Notices to Mariners — <https://www.traficom.fi>
>   - Droneinfo (UAS zones) — <https://www.droneinfo.fi>
> - **Altitude and flight levels are approximations.** Raw source values (ft / FL) are shown together
>   with a converted value. Flight levels are converted as
>   `FL × 100 ft × 0.3048 m` at standard pressure **1013.25 hPa** (1 ft = 0.3048 m). A flight level is a
>   pressure altitude, **not** true altitude above mean sea level; no QNH correction is applied.
> - **3D shapes are visual aids only.** Extrusion walls extend from the terrain to the upper limit;
>   where no vertical limits are published (or a lookup fails) zones are shown flat on the ground.
> - The plugin is provided as-is, without warranty, and is not a substitute for official briefings.
>
> On first start a modal disclaimer is shown; it must be acknowledged once and is not shown again.

---

## Features

- **Static airspace catalogue** from Fintraffic Sky (`zonesfromfile` merged with `geojson` layer
  metadata): R, D, P, UAS layers (UAS Zone, Permissive, Prohibitive, Aerial Filming Permission) and
  optionally FIR, CTR, TMA, CTA, CTA/TMA Delegated, RMZ, FIZ, SECTOR, ADIZ, Åland RAS and other
  miscellaneous layers.
- **Dynamic active zones**: R/D/P activated by NOTAM or AUP, AUP/UUP areas (TRA/TSA/CBA/FBZ), and AIP
  SUP temporary zones, polled on a configurable interval. Permanently active static Prohibited Areas
  (P layer, e.g. EFP10 LOVIISA) and all other visible static-layer features are included in the
  Active zones list as well.
- **NOTAMs**: EFIN NOTAMs (Q-code / F–G limits / circle geometry) polled on a configurable interval;
  by default sorted by valid-from (soonest first, entries without a start time last), with clickable
  column-header sorting available.
- **Vertical limits and airspace metadata**: raw ft/FL plus converted values in the TAKX default
  altitude unit (`altitudeUnits` user preference; metric if unavailable). `UNL`/unknown zones stay
  flat. `detailbypoint`, `aupdetails` and AIP SUP detail responses enrich static features and active
  zones with name, identifier, type, activity type (e.g. `MILOPS`), hours of service (e.g. `H24`),
  airspace class, remarks and working-hours remarks, shown in friendly form (e.g. `R` →
  `Restricted Area (R)`) in the panel and shape descriptions/remarks.
- **Map shape names** start with the airspace/NOTAM designator (e.g. `EFR125`, `A5824/26`) rather
  than internal reconciliation keys; shapes remain keyed internally for stable updates and cleanup.
- **Optional 3D rendering**: top face at the upper limit, terrain-to-top extrusion for surface zones,
  floating cap for elevated lower limits (optional extrusion down to ground), optional lower caps and
  vertical corner outlines.
- **Layer tree + tables**: static layers and dynamic/active layers (R, D, temporary other/restricted,
  TSA, TRA, CBA, FBZ, …) with active counts and a NOTAM toggle; per-layer colours, active-zone and
  NOTAM tables, filters, details (UTC + Europe/Helsinki local time, DST-aware), selecting a row
  highlights the corresponding shape on the map, and "go to" centers it. Table column headers are
  clickable to sort ascending/descending using natural order (`EFR99` before `EFR100`). The Active zones table
  mirrors everything drawn on the map under the current settings: active dynamic zones plus all
  features from visible static layers (including permanently active Prohibited Areas such as
  EFP10 LOVIISA, UAS zones, etc.); NOTAMs are listed in their own tab.
- **New-object alerts** (optional): TAKX notification and/or a selected audio file (or built-in
  chime) when a newly appearing active zone, NOTAM or static airspace feature matches the selected
  object types. Existing objects at plugin start only establish a baseline; a short startup grace
  suppresses the initial data load. Active zones are tracked by designator/type/geometry so
  regenerated API row ids, reordered responses or shared designators (e.g. BVLOS) do not trigger
  false alerts.
- **No CoT / TAK Server sharing** — map display only.

## Default layers

| Default | Layers |
|---|---|
| **ON** | R, D, P, UAS Zone, UAS Permissive, UAS Prohibitive, UAS Aerial Filming Permission, dynamic active zones (TRA/TSA/CBA/FBZ, NOTAM/AUP-activated R/D/P, AIP SUP temporary) |
| **OFF** (toggleable) | FIR, CTR, TMA, CTA, CTA Delegated, TMA Delegated, RMZ, FIZ, SECTOR, ADIZ, Åland RAS, TMA_P, IFR Funnel, noise abatement, other misc layers |

The heavy UAS layers (≈840 features in total) are created in small batches on the Swing EDT with
progress shown in the panel; if the map feels sluggish, turn the UAS sub-layers off in the Layers tab
or the settings dialog.

## How it works

- Data source: `https://api.sky.fintraffic.fi` (Sky API):
  - static layers: `/api/airspace/zonesfromfile`, `/UploadedZones/…`, `/api/airspace/geojson` fallback
  - dynamic zones: `/api/airspace/getzonesbynotam`, `/api/airspace/getaipsuptempozonesactivatedbynotam`,
    `/api/airspace/getdynamicairspacedata/{id}`
  - NOTAMs: `/api/airspace/notamdecode`, `/api/airspace/enroutenotams`
  - vertical limits enrichment: `/api/airspace/detailbypoint` (POST `{}`), `/api/airspace/aupdetails/{desig}`,
    `/api/airspace/getaipsupdetailbydesignator`
- Polling defaults: **dynamic zones 60 s** (minimum 30 s) and **NOTAMs 120 s** (minimum 60 s), both
  configurable in plugin settings and persisted. Static layers are fetched at startup and cached on
  disk (VFS, with a memory fallback). Requests use conditional GET (ETag / Last-Modified), retries with
  backoff and `Retry-After` handling.
- Altitude enrichment (`detailbypoint`) is unlimited in count but paced sequentially (~200 ms) on a
  background thread with progress; results are cached per day in the VFS (negative results 6 h).
- Times are shown in UTC and local `Europe/Helsinki` time (DST-aware), e.g. `2026-12-25 06:00Z
  (08:00 EET)`.

### 3D rendering notes and limitations

- Polygons are rendered at the upper limit (`Absolute` per-vertex elevation). Surface-based zones
  (GND/SFC) extrude from the terrain up to the top face when `extrudeSurfaceZones` is enabled.
- Zones with an elevated lower limit are shown as a floating top face by default; enable
  `extrudeElevatedToGround` to extrude them down to the terrain (TAKX extrusion walls always extend
  from the terrain). The optional lower cap (`showLowerCaps`) and corner outline (`show3dOutline`)
  render the lower limit as separate flat shapes / elevated vertices.
- `UNL`, unknown, invalid or out-of-range limits (upper ≤ 0 m, > 30 000 m, lower > upper) fall back to a
  flat clamp-to-ground polygon.
- Any shape service error falls back to flat rendering for that shape rather than failing the update.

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
`0.1.2-SNAPSHOT`; `-Prelease -Pfinal` builds the release version from `projectVersion.txt`) and copies
it into `/opt/TAKX/plugins`. The jar contains only the plugin classes and
resources; TAKX, TAK kernel, WorldWind and Jackson are **not** bundled (Jackson is referenced through
`@LibraryDependency`; the jar must not contain `gov/takx/**`, `gov/tak/**`, `gov/nasa/**` or
`com/fasterxml/**`). TAKX is configured via `takxInstallDir` in `build.gradle` (default `/opt/TAKX`).

Restart TAKX after installing the jar. On first start, the disclaimer dialog appears before the map
updates begin; acknowledge it to persist the confirmation and continue.

### Versioning and releases

FinNOTAM uses semantic versioning (`MAJOR.MINOR.PATCH`) stored in
[`projectVersion.txt`](projectVersion.txt); the current version is `0.1.2`. Release builds use Gradle's
`-Prelease -Pfinal` flags (which require a clean git working tree). Bump the version before
committing/releasing (PATCH for fixes, MINOR for backward-compatible features/settings, MAJOR for
breaking changes) and update the README version reference.

After committing and pushing the release version, build and publish a GitHub release with the jar
attached:

```bash
scripts/release.sh
```

The script verifies a clean working tree, runs `./gradlew clean test jar -Prelease -Pfinal`, and runs
`gh release create v<version> build/libs/plugin.finnotams-<version>.jar --generate-notes`. It requires
an authenticated `gh` CLI with permission to create releases in the repository.

## Settings

Open the settings dialog from the FinNOTAM panel (gear button):

- **Polling intervals**: dynamic zones (default 60 s, min 30 s), NOTAMs (default 120 s, min 60 s)
- **Map/panel toggles**: show active zones, show NOTAMs
- **3D display**: `renderAltitude3D` (default on), `extrudeSurfaceZones` (default on),
  `extrudeElevatedToGround` (default off), `showLowerCaps` (default off), `show3dOutline` (default off)
- **Cache maintenance**: reset cached data, retry previously failed altitude lookups
- **New-object alerts** (default off, opt-in): master switch "Notify / play sound when a new object
  appears", separate **Show TAKX notification** (TAKX toast) and **Play alert sound** toggles, an
  optional **Sound file** selector (`alertSoundFile`; WAV/AIFF/AU via file chooser, with Clear to
  return to the built-in two-tone chime; falls back to the chime/system beep if the file is missing
  or unplayable), and per-type checkboxes for what triggers an alert. On Linux, audio uses the
  PulseAudio/PipeWire default sink through `paplay` when available, with Java Sound as fallback:
  - Active R/D/P (NOTAM/AUP)
  - AIP SUP temporary zones
  - AUP/UUP TRA, TSA, CBA, FBZ
  - EFIN NOTAMs
  - Static R/D/P & temporary areas, static UAS zones, other static airspace
  - **Test notification / sound** button triggers a sample immediately (using the current ticks)
  The first populated snapshot after startup is used as the baseline and the first 30 seconds are
  quiet, so restarting the plugin/TAKX does not alert for all existing objects. Removed objects are
  forgotten; if one reappears later it counts as newly appearing.
- Layer visibility checkboxes are in the **Layers** tab of the panel

Settings and the disclaimer acknowledgement are persisted in the TAKX VFS (and plugin state) and
restored on subsequent starts.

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

## Attribution

Data sources: Fintraffic Sky (airspace, AUP/UUP, NOTAM), AIS Finland, Traficom / Droneinfo (UAS
zones), Eurocontrol NMB2B (AUP/UUP). FinNOTAM is not affiliated with or endorsed by these
organisations. Fintraffic Sky API is used politely (descriptive User-Agent, conditional requests,
caching, conservative polling intervals).

Author: Stefan Gofferje · © 2026 · Plugin family `net.gofferje.takx.finnotams` · version 0.1.2

## License

Copyright (C) 2026 Stefan Gofferje

FinNOTAM is free software: you can redistribute it and/or modify it under the terms of the GNU
General Public License as published by the Free Software Foundation, either version 3 of the
License, or (at your option) any later version.

This program is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY; without
even the implied warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the GNU
General Public License for more details.

You should have received a copy of the GNU General Public License along with this program. If not,
see <https://www.gnu.org/licenses/>. The full license text is in [`LICENSE`](LICENSE).
