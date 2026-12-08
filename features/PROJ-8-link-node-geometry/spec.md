# PROJ-8: Link–Node Geometry Topology with a Configurable Tolerance

**Status:** Planned
**Created:** 2026-12-07

## Dependencies
- PROJ-3 (Plug-in wiring): plug-in JAR, manifest consistency, definition pins, engine harness
- PROJ-4 (GML reading): files and outcomes, objects, references, void properties
- PROJ-5 (XML schema conformity): the grouped evidence as first built, the TN Road fixtures
- PROJ-7 (Reference resolution): the shared resolution rules (AC-20) and their parameters

## User Stories
- As an issuer, I want to report whether every network link starts at its start node and ends at its end node within a tolerance, so that consumers can trust the network's geometry for routing and network analysis.
- As a profile author, I want to set the link and node types, the tolerance in metres and the projected CRSs my data uses, and resolve node references exactly as the reference check does, so that one definition fits road, rail or water networks in geographic or projected coordinates.
- As a data producer reading the evidence, I want every offending link end with its distance and both positions, the links that could not be assessed with the reason, and a distance histogram, so that I can find the spots on a map and choose a sensible tolerance.
- As an operator, I want no CRS database, no transformation and nothing fetched, and links that cannot be judged never reported as failures, so that the check stays small, safe and honest.

## Out of Scope
- Further topology rules: duplicate nodes, dangling links, connectivity of the whole network, planarity, self-intersections, gaps between the segments of one curve
- Heights: the distance is horizontal; a 3D rule would be a later definition version
- CRS transformations, CRSs other than the built-in ones and the profile's projected ones, `srsName` short forms (`EPSG:4258`) and other non-EPSG forms
- Failing references themselves (PROJ-7 does that, e.g. `WRONG_TARGET_TYPE`); here such ends are only not assessable
- Geometries given by reference, `gml:MultiCurve`, `gml:coordinates`
- Curve segments whose end points are not written as positions (arcs and circles by centre point, clothoids, offset curves, B-splines that are not Bézier curves): computing their end points needs geometry maths the check does not have
- JTS or any other geometry library (dropped from the stack, see Product Decisions)
- The correspondence with the INSPIRE abstract test suite and the Reference Validator: documented in the example profile (PROJ-9) and the README (PROJ-11)
- The full-size performance run (PROJ-10)

## Acceptance Criteria

**Definition and registration**
- [ ] AC-1: Given the main JAR, then it contains `definitions/inspire-tn-link-node-geometry-1.0.json`: a valid OFF 0.3 `AssertionDefinition` (validated with off-core) with `id` `https://open-fitness-framework.org/defs/inspire-tn/link-node-geometry/1.0` and `kind` `test`. It names the INSPIRE Generic Network Model 4.0 properties it reads (`net:centrelineGeometry`, `net:startNode`, `net:endNode` on links, `net:geometry` on nodes, namespace `http://inspire.ec.europa.eu/schemas/net/4.0`).
- [ ] AC-2: Given the `parameterSchema`, then it allows exactly these members, `additionalProperties` being `false` at every level:
  - `linkTypes` and `nodeTypes` (required): non-empty arrays of element names (`namespace` and `localName`);
  - `tolerance` (required): an object with `value` (an OFF decimal string greater than 0, e.g. `"0.5"`: digits with an optional fractional part, no sign, exponent or leading zeros; JSON numbers are not allowed, because OFF 0.3 §4.1 allows only integers as JSON numbers in parameters) and `unit` (exactly `http://qudt.org/vocab/unit/M`); the value is compared as an exact decimal;
  - `projectedCrs` (optional): a non-empty array of unique CRS URIs in the forms of AC-8;
  - `fragmentScope`, `internalUriPrefixes`, `identifierRules` (optional): exactly as in PROJ-7's definition.
- [ ] AC-3: Given the definition's `interpretation`, then it states, in the order of `docs/design-system.md`: the input (PROJ-4's file rules and limits); which links and ends are judged; how node references resolve (PROJ-7's rules); the geometry forms read; the CRS rules, the built-in CRS lists and the distance computation with its accuracy; the end classes and outcome rules; the evidence with the histogram and the caps; and what the definition does not say (heights, transformations, other topology rules, the references themselves).
- [ ] AC-4: Given the main JAR, then the check `https://open-fitness-framework.org/ofe/checks/inspire-tn/link-node-geometry` is in the service file and the plug-in manifest with this definition, the definition is in the pin list, PROJ-3's tests pass, and the engine harness registers it next to the other checks.

**Links, ends and nodes**
- [ ] AC-5: Given the data, then every object whose element name is in `linkTypes` is a link, and each link has two ends: its start (first point of its centreline, `net:startNode`) and its end (last point, `net:endNode`). Each end is judged on its own.
- [ ] AC-6: Given an end's node reference, then it resolves with PROJ-7's rules and the statement's `fragmentScope`, `internalUriPrefixes` and `identifierRules`. The end is **not assessable** with `NODE_MISSING` (no such property), `NODE_VOID` (void property), `NODE_NOT_RESOLVED` (unresolved, ambiguous, invalid, or not assessable in PROJ-7's sense), `NODE_EXTERNAL` (external) or `NODE_WRONG_TYPE` (the target's element name is not in `nodeTypes`).

**Geometries**
- [ ] AC-7: Given a link's `net:centrelineGeometry` with an inline geometry, then its first and last points are read from: `gml:LineString` (`gml:posList` or a sequence of `gml:pos`); `gml:Curve` (first point of the first segment, last point of the last, for curves whose segments are all of the types that write their start and end as positions: `gml:LineStringSegment`, `gml:ArcString`, `gml:Arc`, `gml:Circle` (which ends at its first position), `gml:ArcStringByBulge`, `gml:ArcByBulge`, `gml:GeodesicString`, `gml:Geodesic`, `gml:CubicSpline`, `gml:Bezier`); `gml:CompositeCurve` (first point of its first member, last of its last); `gml:OrientableCurve` (its base curve, reversed with `orientation="-"`). A node's point is read from `gml:Point` with `gml:pos`. Otherwise the end is not assessable with `GEOMETRY_MISSING` (no geometry), `GEOMETRY_BY_REFERENCE` (an `xlink:href` instead of an inline geometry), `GEOMETRY_UNSUPPORTED` (other types, e.g. `gml:MultiCurve`; a curve with any other segment type, e.g. `gml:ArcByCenterPoint`, `gml:CircleByCenterPoint`, `gml:Clothoid`, `gml:OffsetCurve` or a `gml:BSpline` that is not a `gml:Bezier`; or `gml:coordinates`) or `GEOMETRY_INVALID` (a number that does not parse or is not finite, or a coordinate count that does not fit the dimension).
- [ ] AC-8: Given a geometry, then its CRS is the `srsName` on it or inherited from an enclosing geometry, and only these forms are accepted: `http://www.opengis.net/def/crs/EPSG/0/<code>`, `urn:ogc:def:crs:EPSG::<code>` and `urn:ogc:def:crs:EPSG:<version>:<code>`. Its dimension is `srsDimension` on the coordinates or inherited, otherwise that of the CRS: 3 for EPSG 4937 and 4979, 2 for every other built-in CRS and every `projectedCrs` entry (a projected EPSG CRS is two-dimensional; a 3D compound CRS listed in `projectedCrs` needs `srsDimension` in the data). An end is not assessable with `CRS_MISSING` (no `srsName`), `CRS_UNSUPPORTED` (another form, or a CRS that is neither built in nor in `projectedCrs`) or `CRS_MISMATCH` (link point and node point in different CRSs).

**Distance and tolerance**
- [ ] AC-9: Given a geographic CRS (built in: EPSG 4258, 4937, 4326, 4979), then coordinates are read in latitude, longitude order and the distance is the geodesic distance on the GRS80 ellipsoid (4258, 4937) or the WGS 84 ellipsoid (4326, 4979), ignoring heights. A test compares at least 20 point pairs across Europe at distances from 1 mm to 1 km with reference values from an established geodesic implementation, recorded in the test, to within 1 mm.
- [ ] AC-10: Given a projected CRS (built in: EPSG 3034, 3035, 3038 to 3051, 25828 to 25838; or listed in `projectedCrs`), then the distance is the planar Euclidean distance of the first two coordinates, in metres, ignoring heights.
- [ ] AC-11: Given an end with a distance, then it is **within** if the distance is at most `tolerance.value` and **beyond** (`ENDPOINT_BEYOND_TOLERANCE`) otherwise. Given a link whose start and end nodes differ, whose both ends are beyond, and whose first point is within the tolerance of its end node and last point within the tolerance of its start node, then the link is **swapped** (`ENDS_SWAPPED`), reported once instead of two `ENDPOINT_BEYOND_TOLERANCE`. A link whose start and end node are the same object is never swapped.

**Outcome** (the result-reason rule of `docs/design-system.md`)
- [ ] AC-12: Given the judged ends, then the outcome follows this precedence:
  1. `earl:cantTell` with reason `EXECUTION_ERROR` and the limitation `CHECK_PARAMETERS_INVALID` (an invalid identifier rule as in PROJ-7) or `CHECK_CONFIGURATION_INVALID`;
  2. `earl:failed` if at least one end is beyond or one link is swapped;
  3. `earl:cantTell` with reason `INCONCLUSIVE` and the limitation `FILE_NOT_ASSESSABLE` if some file was not read completely;
  4. `earl:inapplicable` if there is no link;
  5. `earl:cantTell` with reason `INCONCLUSIVE` and the limitation `NO_ASSESSABLE_LINK` if there are links but no end could be assessed;
  6. `earl:passed` otherwise; if at least one end was not assessable, the record also has the limitation `LINKS_NOT_ASSESSABLE`.

**Evidence** (the evidence rule of `docs/design-system.md`)
- [ ] AC-13: Given any run that reached `execute`, then it produces exactly one JSON evidence file (`application/json`, role `LOG`) with: the definition id; the effective parameters (link and node types, tolerance, `projectedCrs`, the resolution parameters) and the built-in CRS lists; the counts (links, ends assessed, within, beyond, swapped links, not assessable per code); the file lines with PROJ-4 outcomes; the distance histogram (AC-15); the totals; the `namespaces` map; and the groups.
- [ ] AC-14: Given findings, then failure groups (`ENDPOINT_BEYOND_TOLERANCE` per link type and end, `ENDS_SWAPPED` per link type) and not-assessable groups (per code, marked `kind: notAssessable`) are keyed by code and a message that names the link type and the end, never a value; they share the `maxErrorGroups` cap; occurrences are capped by `maxOccurrencesPerGroup`. Each failure occurrence has file, line, column and the path anchored at the link's `gml:id`, `distance` in metres with three decimals, `node` (the node reference as written, unmasked under PROJ-7's rule), and `linkPoint` and `nodePoint` (the positions as written, with their `srsName`); for a swapped link, both ends.
- [ ] AC-15: Given the assessed ends, then the histogram counts every one of them, whatever the caps, in these buckets of the distance: ≤ 0.001 m, ≤ 0.01 m, ≤ 0.1 m, ≤ 1 m, ≤ 10 m, ≤ 100 m, > 100 m (each end in the smallest bucket that holds it).
- [ ] AC-16: Given the same snapshot, parameters and check configuration, then the evidence bytes are identical, also under the JVM default locales `en-US` and `de-DE`.

**Build**
- [ ] AC-17: Given `pom.xml` and `docs/stack.md` after this feature, then no geometry library is a dependency (the `jts.version` property and the JTS relocation are removed), and the plug-in JAR's content test still passes with no bundled library.

**Through the engine**
- [ ] AC-18: Given the engine harness and synthetic TN Road fixtures (shared with PROJ-5 to PROJ-7), with `linkTypes` `tn-ro:RoadLink`, `nodeTypes` `tn-ro:RoadNode` and a tolerance of 0.5 m (`"value": "0.5"`), then:
  - the valid ETRS89 (EPSG 4258) fixture passes;
  - a fixture with one node 0.4 m from its link end passes, and with that node 0.6 m away fails with one `ENDPOINT_BEYOND_TOLERANCE` occurrence whose `distance` is 0.600 within 1 mm;
  - a fixture with one link drawn in the opposite direction fails with `ENDS_SWAPPED`;
  - the same network in ETRS89 / UTM 32N (EPSG 25832) gives the same outcomes by planar distance, and in a national projected CRS passes only when that CRS is listed in `projectedCrs` (otherwise `NO_ASSESSABLE_LINK`);
  - a fixture whose geometries use `srsName="EPSG:4258"` gives `earl:cantTell` with `NO_ASSESSABLE_LINK` and a `CRS_UNSUPPORTED` group;
  - a fixture with one link's node reference external and all others valid passes with the limitation `LINKS_NOT_ASSESSABLE`;
  - the valid network split into links and nodes files with `#id` references passes with `fragmentScope` `snapshot`;
  - a split snapshot whose nodes file is malformed gives `earl:cantTell` with `FILE_NOT_ASSESSABLE`, not `earl:failed`;
  - a snapshot without links gives `earl:inapplicable`.
- [ ] AC-19: Given PROJ-4's generated dataset of 100,000 road links and their nodes, split over several files, when the check runs with `fragmentScope` `snapshot` in a separate JVM with a maximum heap of 256 MiB, then it completes, and the test report records the heap used and the time taken (scaled proof; PROJ-10 proves the design target).
- [ ] AC-20: Given `./mvnw -B verify` on Java 21 and 25, then all tests of this feature run in it, every check in `.factory/setup.json` is green, the coverage gates hold and forbidden-apis finds no network or process API in the main code.

## Edge Cases
- EC-1: A centreline with a single position, or a `gml:LineString` with fewer than two positions → `GEOMETRY_INVALID`.
- EC-2: A link whose first and last point coincide (a closed loop) with different start and end nodes → each end judged against its own node; swapped only under AC-11.
- EC-3: A 3D geometry (`srsDimension="3"`, EPSG 4937) → heights ignored; a 3D link with a 2D node in a compatible CRS (4937 vs 4258) is `CRS_MISMATCH`, because no CRS equivalence is assumed.
- EC-4: `srsName` given in both accepted forms for the same CRS on link and node (`http://…/EPSG/0/4258` and `urn:ogc:def:crs:EPSG::4258`) → the same CRS, no mismatch.
- EC-5: A node with several `gml:pos` or a `gml:Point` without `gml:pos` → `GEOMETRY_INVALID` for ends that reference it.
- EC-6: Coordinates outside the valid range of a geographic CRS (latitude beyond ±90°) → `GEOMETRY_INVALID`.
- EC-7: A link whose node reference resolves to a node in a file that was read only partly, where the node lies in the part that was read → judged normally.
- EC-8: Millions of ends beyond tolerance → one group per link type and end, exact counts, the histogram complete, the first `maxOccurrencesPerGroup` occurrences listed; memory stays bounded.
- EC-9: A tolerance smaller than the coordinates' precision (e.g. 0.0001 m with centimetre coordinates) → computed as given; the histogram shows the situation.
- EC-10: The deadline passes during reading → reading stops (PROJ-4) and the OFE records `CHECK_TIMEOUT`.

## Technical Requirements (optional)
- Reading through PROJ-4's reader, node resolution through PROJ-7's shared rules; no geometry library and no CRS database; no new runtime library.
- Node positions and the index live only inside one `execute` call (`docs/stack.md`).
- Reference distances for AC-9 are computed once with an established geodesic implementation outside the build and recorded in the test; the build does not depend on it.

## Open Questions
- [ ] _none_

## Product Decisions
- A test, not a measurement: topology is structural, and a profile would almost always require all links to fit (2026-12-07).
- Each link end is within, beyond or not assessable; a link drawn backwards is reported once as `ENDS_SWAPPED`, because a direction error matters for routing (2026-12-07).
- `passed` with some ends not assessable carries the limitation `LINKS_NOT_ASSESSABLE`; links but none assessable gives `cantTell` with `NO_ASSESSABLE_LINK`; no link gives `inapplicable` (2026-12-07).
- The definition is TN-specific and fixes the net 4.0 properties; `linkTypes` and `nodeTypes` make it usable for road, rail and water networks (2026-12-07).
- Node references resolve exactly as in PROJ-7, with the same parameters, so the two checks never disagree; reference problems make an end not assessable here and fail in PROJ-7 (2026-12-07).
- Tolerance always in metres; horizontal distance; geodesic on the ellipsoid for the built-in ETRS89 and WGS 84 geographic CRSs, planar for the built-in ETRS89 projections and the profile's `projectedCrs`; only `srsName` forms with a defined axis order; no transformations. A CRS library with the EPSG database was rejected as too large for distances between nearby points (2026-12-07).
- Geometries: line strings, curves with any segments (the multi-part case), composite and orientable curves, points; heights ignored; a 3D rule can come as a later definition version (2026-12-07).
- Evidence: failure and not-assessable groups, distances with millimetre precision, both positions as written for map lookup, and a distance histogram over all assessed ends to help choose the tolerance (2026-12-07).
- JTS is dropped from the stack: the check needs only end points, a planar and a geodesic distance; the plug-in then bundles no third-party runtime library, and PROJ-3's sample still shows shading and relocation for template users. Later rules that need a geometry library (validity, planarity) bring one in their own spec (2026-12-07).
- Answers on issue #24 during the build (2026-12-08), recorded here after the merge:
  - Curve segments: only types that write their start and end as positions are read; any other type makes the geometry `GEOMETRY_UNSUPPORTED`, because reading a centre or control point as an end point would give a wrong position (answer A).
  - Dimension: without `srsDimension`, a `projectedCrs` entry is two-dimensional (answer A).
  - `tolerance.value` is an OFF decimal string, because OFF 0.3 §4.1 allows only integer JSON numbers in parameters and a JSON number could never state 0.5 m; a single notation keeps equivalent profiles byte-identical (answer A).
