# PROJ-9: Example Profile, Fixtures and End-to-End Tests with the Released OFE

**Status:** Planned
**Created:** 2026-12-08

## Dependencies
- PROJ-5, PROJ-6, PROJ-7, PROJ-8: the four checks, their definitions and the vendored artifacts
- PROJ-3: the plug-in JAR and its manifest
- **An OFE release that contains off-engine PROJ-19** (plug-in manifest v1), published on Maven Central (`off-engine-spi`, `off-engine-core`, `off-engine-cli` with its runnable JAR) and as the image `ghcr.io/open-fitness-framework/off-engine` on GHCR. off-engine 0.1.0 does not qualify. **off-engine 0.2.0 (released 2026-12-08) is the first that does:** all of it is on Maven Central (`off-engine-cli-0.2.0-all.jar` included) and the image `ghcr.io/open-fitness-framework/off-engine:0.2.0` is on GHCR; it also contains off-engine PROJ-20 (check workers, runner protocol v4), PROJ-21 (plug-in allowlist) and PROJ-24, and still uses off-core 0.1.0.

## User Stories
- As a profile author, I want an example profile for routing on INSPIRE TN Road data that pins the four definitions and the vendored artifacts, so that I can copy and adapt it instead of writing one from scratch.
- As an issuer or operator, I want proof that the plug-in works with the released OFE as I will run it (the CLI, and `ofe serve` with the check runner from a derived image), so that I can install it with confidence.
- As a consumer of reports, I want reports on the example fixtures evaluated against the example profile with the expected decisions, so that I can see that the definitions, the profile and the evaluation fit together.
- As a template user, I want small fixtures that each break exactly one thing, so that I can try the plug-in and see what each check reports.

## Out of Scope
- The README and the installation guide (PROJ-11), which use this feature's profile, fixtures and Dockerfile
- Releasing and publishing (PROJ-12, PROJ-13)
- An off-conformance adapter for the plug-in: off-conformance tests OFF implementations; the OFE passes it as an issuer in off-engine
- Real national data; performance (PROJ-10)
- A plug-in allowlist or any other optional OFE security setting beyond what the released OFE requires by default; the `checks.allowlist_missing` warning that `ofe serve` and `ofe runner` log without an allowlist is expected in the service path (PROJ-11's Compose example sets the allowlist)

## Acceptance Criteria

**Example profile**
- [ ] AC-1: Given `artifacts/profiles/inspire-tn-road-routing-1.json`, then it is a valid OFF 0.3 `FitnessProfile` (validated with off-core) with `id` `https://open-fitness-framework.org/profiles/inspire-tn-road-routing/1`, a `purpose` for routing on a national road network, and exactly these requirements:

  | `id` | Statement | Condition |
  |---|---|---|
  | `schema-valid` | XML schema conformity: the TN Road bundle, entry schemas `RoadTransportNetwork.xsd` 4.0 and WFS 2.0 `wfs.xsd` | `earl:passed` |
  | `routing-codes` | codelist conformance: `tn:direction` in `tn:TrafficFlowDirection` → LinkDirectionValue, `tn:restriction` → AccessRestrictionValue | value = 1 |
  | `descriptive-codes` | codelist conformance: `tn-ro:formOfWay` → FormOfWayValue, `tn-ro:formOfRoadNode` → FormOfRoadNodeValue, `tn-ro:surfaceCategory` → RoadSurfaceCategoryValue | value ≥ 0.99 |
  | `references` | reference resolution: `net:startNode`, `net:endNode` → `tn-ro:RoadNode`; `net:element` → `tn-ro:RoadLink`, `tn-ro:RoadNode`; `fragmentScope` `snapshot` | `earl:passed` |
  | `link-node-geometry` | link–node geometry: `tn-ro:RoadLink`, `tn-ro:RoadNode`, tolerance `"0.01"` m, `fragmentScope` `snapshot` | `earl:passed` |

- [ ] AC-2: Given the profile's statements, then every definition `ArtifactRef` equals one in the plug-in's pin list and every pinned artifact (schema bundle, codelist snapshots) is listed in `artifacts/artifacts.json`; the profile itself is listed there with its digest. Its `evidence` constraints are only generic: complete coverage and an assessment age of at most one year; it has no issuer or method allowlist.
- [ ] AC-3: Given each requirement's `description`, then it says in one or two sentences what is required, and names the corresponding test of the INSPIRE abstract test suite for Transport Networks (TN data specification, Annex A) and of the INSPIRE Reference Validator, or says that there is none; each named test is checked against those sources and cited with its identifier.

**Fixtures**
- [ ] AC-4: Given `src/test/resources/fixtures/e2e/`, then it contains seven snapshots, each about 10 road links with their nodes and the four network properties, ETRS89 (EPSG 4258), in a `wfs:FeatureCollection`, all derived from one valid base and kept byte-exact (`.gitattributes`):
  - `valid`: the base;
  - `schema-error`: one element in the wrong order;
  - `wrong-direction-code`: one `tn:direction` that is not in LinkDirectionValue;
  - `unknown-form-of-way`: one of ten `formOfWay` codes misspelled;
  - `dangling-node`: one `net:endNode` to a node that does not exist;
  - `node-within` and `node-beyond`: one node 9 mm and 11 mm from its link end (geodesic distance);
  - `split`: the base in separate links, nodes and properties files with `#id` references.
- [ ] AC-5: Given the example profile and each fixture, then exactly one requirement changes its outcome compared with `valid`, as in this table (other records may show the defect in their counts or limitations but keep their outcome):

  | Fixture | Requirement not met | Decision |
  |---|---|---|
  | `valid`, `node-within`, `split` | none | FIT |
  | `schema-error` | `schema-valid` | NOT_FIT |
  | `wrong-direction-code` | `routing-codes` | NOT_FIT |
  | `unknown-form-of-way` | `descriptive-codes` (below 0.99) | NOT_FIT |
  | `dangling-node` | `references` (the topology record keeps `earl:passed` with `LINKS_NOT_ASSESSABLE`) | NOT_FIT |
  | `node-beyond` | `link-node-geometry` | NOT_FIT |

**OFE version**
- [ ] AC-6: Given `pom.xml`, then `off-engine-spi`, `off-engine-core` and the runnable `ofe` JAR (`off-engine-cli`, classifier `all`) use the latest released OFE version that contains PROJ-19 at the time of the build (0.2.0 at the handover), no snapshot; the image tag of AC-13 is the same version; `docs/stack.md` and `CHANGELOG.md` (created if missing) state the minimum supported OFE version; PROJ-3's tests pass with it.

**CLI path** (in every `./mvnw -B verify`)
- [ ] AC-7: Given the packaged plug-in JAR in a plug-in directory, when `ofe checks list --plugin-dir <dir> --json` runs, then it exits 0 and lists the four checks with their ids, versions and definitions as in the manifest and the JAR with its SHA-256.
- [ ] AC-8: Given the same directory, when `ofe checks list --verify --plugin-dir <dir>` runs, then it exits 0.
- [ ] AC-9: Given each fixture, when `ofe assess` runs with the example profile, the plug-in directory, `artifacts/` as artifact directory and a signing key generated at test time, then it exits 0 and writes a signed report with one record per requirement.
- [ ] AC-10: Given each report, then off-core verifies it: the signature with the generated key's public key, the report structure, and every record against its definition (including the definitions' consistency rules).
- [ ] AC-11: Given each report, when off-core evaluates it against the example profile with a trust policy that trusts the generated key and a fixed evaluation time, then the decision and the unmet requirement are exactly those of AC-5.
- [ ] AC-12: Given the CLI path, then it runs in every `./mvnw -B verify` as integration tests that start the released `ofe` JAR as a separate process; the JAR is downloaded by Maven at build time, nothing at check time.

**Service path** (CI job with Docker)
- [ ] AC-13: Given `deploy/derived-image/Dockerfile`, then it builds `FROM ghcr.io/open-fitness-framework/off-engine:<pinned version>` an image that adds the plug-in JAR to the OFE's plug-in directory and `artifacts/` to its artifact directory, changes nothing else, and passes `hadolint --failure-threshold error` (a `dockerfile` check is added to `.factory/setup.json`).
- [ ] AC-14: Given `deploy/compose.e2e.yml`, then it starts `ofe serve` and `ofe runner` from the derived image with the settings the pinned OFE release documents for the runner (no network, no secrets, read-only root filesystem, shared job volume) and a signing key generated at container start; `/readyz` of the OFE answers 200, which also proves that OFE and runner agree on the registry digest (no `RUNNER_MISMATCH`).
- [ ] AC-15: Given the running services, when the `valid` and the `dangling-node` fixtures are assessed through the job API with the example profile, then the jobs succeed, their reports pass AC-10 and AC-11, and their records equal those of the CLI path for the same fixture except for ids, times and signatures.
- [ ] AC-16: Given the service path, then it runs as its own job in `.github/workflows/ci.yml` on every pull request and push to `main`, and is skipped for documentation-only changes like the other jobs; the factory's job image has no Docker daemon, so the factory proves it on GitHub, and asks in its issue if it cannot trigger the job.

**Documents and build**
- [ ] AC-17: Given `docs/PRD.md` and `docs/briefing.md`, then their success criterion about verifying reports says: the reports verify with off-core, and evaluating them with off-core against the example profile gives the expected decisions (FIT for the valid fixtures, NOT_FIT on exactly the broken requirement).
- [ ] AC-18: Given `./mvnw -B verify` on Java 21 and 25, then the CLI path runs in it, every check in `.factory/setup.json` is green, and the coverage gates and forbidden-apis still hold for the main code.

## Edge Cases
- EC-1: The pinned OFE release changes the text output of `checks list` → the tests assert on its `--json` output and exit codes only.
- EC-2: The image for the pinned version is not on GHCR yet → the service path cannot run; the factory asks instead of falling back to another version.
- EC-3: A local machine without Docker → the service tests are skipped with a message that names the CI job; the CLI path still runs.
- EC-4: The profile's maximum assessment age → evaluation uses a fixed time close to the reports' issue time, so tests never expire.
- EC-5: A newer OFE release appears while this feature is built → the factory keeps the version it started with and notes the newer one; upgrading is a separate PR (runbook "New OFE release").
- EC-6: The released OFE refuses the plug-in (`PLUGIN_MANIFEST_INVALID`, `PLUGIN_MANIFEST_MISMATCH`) although PROJ-3's tests pass → a gap between PROJ-3's consistency test and the released OFE; the factory fixes the plug-in and PROJ-3's test together and reports it.
- EC-7: The `split` fixture's `#id` references with the profile's `fragmentScope` `snapshot` → resolved across files; with `file` they would fail (already covered by PROJ-7).

## Technical Requirements (optional)
- Signing keys and trust policies are generated at test time, never committed.
- The service path uses only test values; no secret in `deploy/`.
- The fixtures and the profile are used again by PROJ-11 (README) and PROJ-12 (artifacts archive).

## Open Questions
- [ ] _none_

## Product Decisions
- The example profile serves routing on a national road network with five requirements: schema validity, strict codes for direction and access restriction (value 1), tolerant descriptive codes (≥ 0.99), references with `fragmentScope` `snapshot`, and link–node geometry within 1 cm; only generic evidence constraints. Two codelist requirements show what profiles can do and keep a wrong direction code from slipping through (2026-12-08).
- The INSPIRE ATS and Reference Validator correspondence lives in the requirements' descriptions, as decided in PROJ-5 (2026-12-08).
- Seven fixtures derived from one valid base, each changing exactly one requirement's outcome; other records may show the defect in counts or limitations (2026-12-08).
- End-to-end through the released OFE on two paths: the CLI in every build, and `ofe serve` with the runner from a derived image in a CI job with Docker; the derived image is also one of the README's installation examples, beside PROJ-11's Compose example (2026-12-08).
- The spec fixes no runner protocol version: off-engine PROJ-20 (check workers) moved the runner protocol from v3 to v4 on off-engine's `main` before either was released, so the service path follows the protocol and runner settings of the pinned release (2026-12-08).
- Reports are verified with off-core and evaluated with off-core against the example profile (FIT / NOT_FIT), like off-engine's Appendix A test. The briefing's "off-conformance issuer checks" are dropped: off-conformance tests implementations, and the OFE already passes it (2026-12-08).
- The OFE pin moves to the latest release with PROJ-19 at build time; the minimum supported version is documented (2026-12-08).
- off-engine 0.2.0, released on 2026-12-08, is the first release with PROJ-19 and the version this feature starts with; it ships runner protocol v4, so the service path follows 0.2.0's runner settings (`deploy/compose.test.yml` and `docs/operations.md` of off-engine at `v0.2.0`), including the check workers' memory (2026-12-08).
