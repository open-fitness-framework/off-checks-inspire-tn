# Design: PROJ-8 Link–Node Geometry Topology with a Configurable Tolerance

**Spec:** [spec.md](spec.md)

## A) Components
```
LinkNodeGeometryCheck (…tn.topology, the public Check)
+-- id, version, definitions, openDefinition          cheap, no side effects (AC-1, AC-4)
+-- execute: one run = one statement
    +-- check configuration    maxErrorGroups, maxOccurrencesPerGroup (shared CheckSettings);
    |                          invalid -> cantTell EXECUTION_ERROR CHECK_CONFIGURATION_INVALID
    +-- parameters             linkTypes, nodeTypes, tolerance, projectedCrs and PROJ-7's
    |                          ResolutionParameters; an invalid identifier rule or a projectedCrs
    |                          entry that names a built-in geographic CRS ->
    |                          cantTell EXECUTION_ERROR CHECK_PARAMETERS_INVALID (AC-2, AC-12)
    +-- reading 1 (index)      PROJ-4's GmlReader with the identifier rules: file outcomes,
    |                          objects, references (one pass over every file)
    +-- reading 2 (nodes)      tn.gml GeometryReader over the files that hold node objects:
    |                          one point per node (gml:Point/gml:pos), its CRS and its text
    +-- reading 3 (links)      tn.gml GeometryReader over the files that hold link objects:
    |                          per link the first and last point of the centreline, the
    |                          net:startNode / net:endNode elements and the link's path;
    |                          each link is judged as soon as it ends (document order)
    +-- node resolution        shared ReferenceResolver with nodeTypes as target types (AC-6)
    +-- CRS rules              the accepted srsName forms, built-in and projectedCrs lists (AC-8)
    +-- distance               geodesic on GRS80/WGS 84 (Vincenty, pure Java) or planar (AC-9, AC-10)
    +-- judgement              within / beyond / swapped / not assessable with its code (AC-11)
    +-- findings               shared grouped evidence (tn.evidence): failure groups and
    |                          not-assessable groups; occurrence details kept beside them (AC-14)
    +-- histogram              seven buckets over every assessed end (AC-15)
    +-- outcome                precedence of AC-12; details with the totals
    +-- evidence               one JSON file, role LOG, also for cantTell (AC-13)

tn.gml (extended, shared GML reading)
+-- GeometryReader             NEW: streams one file through HardenedXml (PROJ-4's hardening,
|                              limits, outcomes) and hands link and node geometries to a sink;
|                              no second parser, no document tree
+-- GeometryProblem, GmlPosition, EndPoints, NodeProperty   its results
+-- GmlSnapshot                two lookups added: first object of a file, reference at a position

tn.evidence (extended)
+-- JsonOut                    writes decimal numbers (distances, tolerance, histogram bounds)

src/main/resources/definitions/inspire-tn-link-node-geometry-1.0.json   the definition (AC-1 to AC-3)
plug-in manifest, service file, PinnedDefinitions                       registration (AC-4)
pom.xml, docs/stack.md                                                  JTS removed (AC-17)
```

## B) Data Model
Nothing is stored beyond one `execute` call; nothing is written except the evidence file.

- **Parameters:** link and node type names (order kept), tolerance value (an OFF decimal string such as `"0.5"`, read as an exact decimal and echoed as written in the evidence) and unit, projected CRS URIs (as given) with their EPSG codes, and PROJ-7's resolution parameters.
- **Node points** (only for objects whose name is in `nodeTypes`): first and second coordinate (two numbers), EPSG code of its CRS, a problem code if the point could not be read, and the position as written (kept compactly as bytes, at most 256 characters, otherwise `{value}`). An array maps an object number to its node slot.
- **Link** (never stored): judged when its end tag is read; afterwards only the counts, the histogram and the listed occurrences remain.
- **End of a link:** within, beyond, or not assessable with one of 12 codes (`NODE_MISSING`, `NODE_VOID`, `NODE_NOT_RESOLVED`, `NODE_EXTERNAL`, `NODE_WRONG_TYPE`, `GEOMETRY_MISSING`, `GEOMETRY_BY_REFERENCE`, `GEOMETRY_UNSUPPORTED`, `GEOMETRY_INVALID`, `CRS_MISSING`, `CRS_UNSUPPORTED`, `CRS_MISMATCH`).
- **Counts:** links, ends, ends assessed, within, beyond, swapped links, not assessable per code; histogram buckets ≤ 0.001, ≤ 0.01, ≤ 0.1, ≤ 1, ≤ 10, ≤ 100, > 100 m.
- **Group and occurrence:** as in PROJ-5 to PROJ-7, plus per occurrence `distance` (metres, three decimals), `node` (PROJ-7's unmasked-target rule), `linkPoint` and `nodePoint` (`position` as written and `srsName`); a swapped link has `start` and `end` with these members each. Not-assessable occurrences have `node` where a reference exists and `geometry` (`link` or `node`) where the code concerns a geometry or CRS.

## C) Technical Decisions
- **Three reading passes, all through PROJ-4's hardening.** Pass 1 is PROJ-4's index (needed for the shared node resolution). Pass 2 reads only files that contain nodes and keeps one point per node. Pass 3 reads only files that contain links and judges every link at its end tag, so the link's path, its positions as written and the node data are at hand without storing links. Files are re-read, never held in memory; this keeps the 1-million-link design target inside 2 GiB (node points are about 40 bytes each).
- **Geometry reading as a small state machine on HardenedXml events** in `tn.gml` (`GeometryReader`, like PROJ-6's `PropertyReader`), not a second parser. It counts objects exactly as PROJ-4 does (elements with a GML 3.2 `gml:id`), so an object is matched to PROJ-4's index by its number; the node references are matched by their position (file, line, column).
- **Geometry rules** (AC-7, and the human's answers of 2026-12-08):
  - `gml:LineString`: `gml:posList` or a sequence of `gml:pos`; at least two positions.
  - `gml:Curve`: `gml:segments` with only `gml:LineStringSegment`, `gml:ArcString`, `gml:Arc`, `gml:Circle`, `gml:ArcStringByBulge`, `gml:ArcByBulge`, `gml:GeodesicString`, `gml:Geodesic`, `gml:CubicSpline`, `gml:Bezier`; first point of the first segment, last point of the last; a `gml:Circle` ends where it starts (its first position). Any other segment type gives `GEOMETRY_UNSUPPORTED`.
  - `gml:CompositeCurve`: first point of its first `gml:curveMember`, last of its last; `gml:OrientableCurve`: its `gml:baseCurve`, reversed with `orientation="-"`. Members and base curves nest freely.
  - Node: `net:geometry` with `gml:Point` and exactly one `gml:pos`.
  - `xlink:href` on the geometry property, a member or a base curve → `GEOMETRY_BY_REFERENCE`; `gml:pointProperty`, `gml:pointRep`, `gml:coordinates`, `gml:MultiCurve` or any other type → `GEOMETRY_UNSUPPORTED`; no geometry or a void property → `GEOMETRY_MISSING`.
  - A problem anywhere in a link's geometry applies to both of its ends (the first one in document order wins); GML's descriptive children (`gml:name`, `gml:description`, …) are ignored.
  - Numbers follow the `xs:double` lexical form and must be finite; `INF`, `NaN`, Java-only forms (hex, `1d`) and overflow are `GEOMETRY_INVALID`, as is a count that is not a multiple of the dimension, a `gml:pos` with another count, a `srsDimension` that is not an integer ≥ 2, or a latitude beyond ±90° or longitude beyond ±180° at a judged point of a geographic CRS.
- **CRS** (AC-8): `srsName` is taken from the element with the coordinates or the nearest enclosing geometry element that has one; `srsDimension` the same way, otherwise the CRS's own dimension (4937, 4979: 3; all other built-in and every `projectedCrs` entry: 2, per the human's answer). Accepted forms are compared exactly after trimming XML whitespace; the code has no leading zero. Two forms of the same code are the same CRS; no other equivalence (EC-3, EC-4).
- **Precedence inside one end:** node reference codes first, then the link's geometry and CRS, then the node's geometry and CRS, then `CRS_MISMATCH`. A geometry that cannot be split into positions because its CRS is missing or unknown reports the CRS code.
- **Distances in pure Java with `StrictMath`** (same bits on every platform, AC-16):
  - geodesic: Vincenty's inverse formula on GRS80 (4258, 4937) or WGS 84 (4326, 4979), converging to 10⁻¹² rad, accurate far below 1 mm for the distances that matter; for nearly antipodal points, where it does not converge, a great-circle approximation is used (stated in the interpretation; such distances are far beyond any tolerance);
  - planar: `hypot` of the first two coordinates.
  - The reference values of AC-9 were computed once with GeographicLib-Java 2.0 (`Geodesic.Inverse`, Karney 2013) outside the build and are recorded as literals in the test with the tool and version.
- **Within, beyond, swapped** (AC-11): compared at full precision (`distance ≤ tolerance` is within); the evidence rounds half up to millimetres. Swapped needs both ends beyond, different start and end node objects, and the crossed distances (first point to end node, last point to start node) within the tolerance in matching CRSs; it is reported once and its ends still count as assessed and in the histogram (assessed = within + beyond + 2 × swapped).
- **A file that stops early** (EC-7): what was read before the stop counts, as in PROJ-4; a geometry counts only if its element ended, a link or node that did not end is judged with what was read.
- **`projectedCrs` naming a built-in geographic CRS** gives `CHECK_PARAMETERS_INVALID`: the parameter schema cannot express it, and planar distances on degrees would be wrong.
- **Groups**: failure groups per link type and end (`ENDPOINT_BEYOND_TOLERANCE`) and per link type (`ENDS_SWAPPED`); not-assessable groups per code, link type and end, with `kind: notAssessable`; reading problems that stopped a file stay groups as in PROJ-5 to PROJ-7, with `kind: readingProblem` (failures have `kind: failure`). Messages name elements with the evidence's prefixes (PROJ-7's approach).
- **No geometry library** (AC-17): `jts.version` and the JTS relocation leave `pom.xml`; `docs/stack.md` already records the decision.
- **Performance (AC-19)**: the scaled run uses PROJ-4's generator with `#id` references and `fragmentScope` `snapshot` in a separate 256 MiB JVM, like PROJ-7's.

## D) Dependencies
- No new packages. `off-core` (JSON model) and `off-engine-spi` (provided), JDK `java.xml`.
- Test: the engine harness (PROJ-3), PROJ-4's dataset generator, new small TN Road fixtures under `src/test/resources/fixtures/topology/`.

## E) Backend Needed?
No. A library inside the plug-in JAR.

## F) Operations
- **New dependencies → health check:** none (no service)
- **New state → `state`:** none
- **New secrets (names only):** none
- **Feature flag:** none

## Decision Log
- **Decision:** three reading passes, links judged in pass 3 | **Alternative:** one extra pass storing all link end points | **Trade-off:** files with both nodes and links are read three times, but links are never stored and paths and positions as written are available directly (2026-12-08)
- **Decision:** Vincenty's inverse formula | **Alternative:** a port of Karney's algorithm (GeographicLib) | **Trade-off:** far less code and no third-party code, accurate to well under 1 mm for every distance a tolerance can sensibly decide; only nearly antipodal points fall back to an approximation (2026-12-08)
- **Decision:** a problem anywhere in a link's geometry makes both ends not assessable | **Alternative:** judge each end from the member it comes from | **Trade-off:** stricter, but follows the answer "a curve that has any other segment type" and keeps the rule simple (2026-12-08)
- **Decision:** one not-assessable message per code, link type and end, with `geometry: link|node` on the occurrence | **Alternative:** separate groups for link and node geometries | **Trade-off:** the groups stay "per code" as the spec says, the occurrence still tells where the problem is (2026-12-08)
- **Decision:** a `projectedCrs` entry naming a built-in geographic CRS is `CHECK_PARAMETERS_INVALID` | **Alternative:** ignore it silently | **Trade-off:** a profile with this mistake gets no result, but never wrong planar distances on degrees (2026-12-08)
- **Decision:** `tolerance.value` is an OFF decimal string (`"0.5"`, pattern without sign, exponent or leading zeros, greater than 0); JSON numbers are refused by the parameter schema | **Alternative:** a JSON integer or a decimal string; integer millimetres | **Trade-off:** OFF 0.3 section 4.1 allows only integer JSON numbers in parameters, so a JSON number could never state 0.5 m; the human chose option A on issue #24 (2026-12-08)
