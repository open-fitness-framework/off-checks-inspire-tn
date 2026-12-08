# QA Report: PROJ-8 Link–Node Geometry Topology with a Configurable Tolerance (#24)

**Spec:** [spec.md](spec.md) · **Design:** [design.md](design.md)
**Tested on:** 2026-12-08 · **Commit:** `3a7e9da` (feature code; this report is committed on top)

## Result
**Production-ready:** Yes
- Acceptance criteria: 20 of 20 passed (AC-2 as amended by the human's decision on issue #24, AC-20 on Java 21 locally, Java 25 in the CI matrix of the PR)
- Bugs: Critical 0 · High 0 · Medium 0 · Low 0

## Decisions from issue #24 that refine the spec
- AC-7: `gml:Curve` is read only when all its segments write their end points as positions (LineStringSegment, ArcString, Arc, Circle, ArcStringByBulge, ArcByBulge, GeodesicString, Geodesic, CubicSpline, Bezier); other segment types give `GEOMETRY_UNSUPPORTED`.
- AC-8: a CRS from `projectedCrs` without `srsDimension` is two-dimensional.
- AC-2: `tolerance.value` is an OFF decimal string (`"0.5"`, greater than 0, no sign, exponent or leading zeros), because OFF 0.3 section 4.1 allows only integer JSON numbers in parameters. The engine refuses a JSON number, zero and another unit (tested through the harness).

## Acceptance Criteria
- ✅ AC-1: the JAR contains the definition, validated with off-core, kind `test`, naming the net 4.0 properties (LinkNodeGeometryCheckTest).
- ✅ AC-2: parameter schema with `additionalProperties: false` at every level; tolerance value as a decimal string with pattern, unit constant; `projectedCrs` and PROJ-7's members (LinkNodeGeometryCheckTest, ParametersTest, LinkNodeGeometryIT).
- ✅ AC-3: the interpretation states input, links and ends, node resolution, geometry forms, CRS rules and distances, outcomes, evidence and what is not said.
- ✅ AC-4: service file, plug-in manifest and pin list agree (manifest consistency, PluginJarIT); the harness registers the check next to the other three.
- ✅ AC-5: each link has two ends judged on their own (LinkNodeGeometryTest).
- ✅ AC-6: NODE_MISSING, NODE_VOID, NODE_NOT_RESOLVED, NODE_EXTERNAL, NODE_WRONG_TYPE via PROJ-7's resolver with fragmentScope, internalUriPrefixes and identifierRules.
- ✅ AC-7: LineString (posList and pos sequence), Curve with the allowed segment types, Circle, CompositeCurve, OrientableCurve with `-`; GEOMETRY_MISSING, _BY_REFERENCE, _UNSUPPORTED, _INVALID.
- ✅ AC-8: srsName on the geometry or inherited, the three EPSG forms; CRS_MISSING, CRS_UNSUPPORTED, CRS_MISMATCH.
- ✅ AC-9: Vincenty on GRS80 / WGS 84; 20+ pairs across Europe from 1 mm to 1 km agree with GeographicLib-Java 2.0 reference values within 1 mm (DistancesTest; values recorded in the test).
- ✅ AC-10: planar distance for the built-in ETRS89 projections and listed `projectedCrs`; heights ignored.
- ✅ AC-11: equal to the tolerance is within; beyond is ENDPOINT_BEYOND_TOLERANCE; ENDS_SWAPPED once; same start and end node never swapped.
- ✅ AC-12: precedence EXECUTION_ERROR, failed, FILE_NOT_ASSESSABLE, inapplicable, NO_ASSESSABLE_LINK, passed with LINKS_NOT_ASSESSABLE.
- ✅ AC-13: one JSON LOG evidence with id, effective parameters (tolerance echoed as its decimal string), CRS lists, counts, file lines, histogram, totals, namespaces, groups.
- ✅ AC-14: failure and notAssessable groups, shared caps, occurrences with distance (three decimals), node, linkPoint and nodePoint with srsName.
- ✅ AC-15: histogram counts every assessed end whatever the caps.
- ✅ AC-16: identical bytes under en-US and de-DE.
- ✅ AC-17: no JTS, no `jts.version`, no relocation; the JAR content test passes without a bundled library.
- ✅ AC-18: all nine harness cases at 0.5 m through the real engine (LinkNodeGeometryIT, 14 tests): valid passes; 0.4 m passes, 0.6 m fails with distance 0.600; swapped; UTM 32N same outcomes; national CRS only with `projectedCrs`; `EPSG:4258` gives NO_ASSESSABLE_LINK with CRS_UNSUPPORTED; external node passes with LINKS_NOT_ASSESSABLE; split network passes with snapshot scope; malformed nodes file gives FILE_NOT_ASSESSABLE; no links gives inapplicable.
- ✅ AC-19: 100,000 links over 12 files (197 MiB) in a separate JVM with -Xmx256m: PASSED, 200,000 ends assessed, heap pool peaks 247.8 MiB of 256 MiB, 6.0 s (TopologyBudgetTest output).
- ✅ AC-20: `./mvnw -B verify` green on Java 21 (545 unit tests, 61 integration tests, coverage, Error Prone + NullAway, forbidden-apis, javadoc); format, actionlint and reproducibility checks green. Java 25 runs in the CI matrix of the PR.

## Edge Cases
- ✅ EC-1: fewer than two positions → GEOMETRY_INVALID.
- ✅ EC-2: closed loop judged against each node.
- ✅ EC-3: 3D heights ignored; 4937 vs 4258 is CRS_MISMATCH.
- ✅ EC-4: http and urn forms of one code are the same CRS.
- ✅ EC-5: Point with several or no gml:pos → GEOMETRY_INVALID.
- ✅ EC-6: latitude out of range → GEOMETRY_INVALID at the point judged.
- ✅ EC-7: link in a partly read file judged with what was read.
- ✅ EC-8: caps keep counts and histogram exact (groupsBeyondTheCapAreCounted, histogram test).
- ✅ EC-9: tolerance "0.0001" computed as given.
- ✅ EC-10: an interrupted run stops; the engine records the timeout.

## Bugs
- None open. Found and fixed during this build: the engine refused every sub-metre tolerance as a JSON number (OFF 0.3 §4.1); resolved by the decimal-string decision.

## Security
- No findings. No network or process API in main code (forbidden-apis); hardened XML reading from PROJ-4; evidence contains only gml:ids, positions, accepted srsNames and unmasked plain node references; long positions and other references are masked as {value}. No keys or tokens in the repo.

## Automated Tests
- Unit: 545 (all green) · Integration (engine harness, packaged JAR): 61 (all green) · Budget run: TopologyBudgetTest

## Screenshots
- None: the plug-in has no UI.
