# Design: PROJ-9 Example Profile, Fixtures and End-to-End Tests with the Released OFE

**Spec:** [spec.md](spec.md)

## A) Components
```
artifacts/
+-- profiles/inspire-tn-road-routing-1.json     the example profile (five requirements)
+-- artifacts.json                              + the profile, with its digest

src/test/resources/fixtures/e2e/                eight snapshots (valid base + seven variants)
+-- valid/ schema-error/ wrong-direction-code/ unknown-form-of-way/
+-- dangling-node/ node-within/ node-beyond/    road-network.gml each
+-- split/                                      road-links.gml, road-nodes.gml, network-properties.gml

src/test/java/…/tn/e2e/                         end-to-end tests
+-- E2e                    profile, fixtures and the expected decision per fixture (AC-5 table)
+-- E2eFixturesTest        rebuilds every variant from the base, byte for byte (AC-4)
+-- ExampleProfileTest     off-core profile validation, pins, constraints, citations (AC-1..3)
+-- DerivedImageTest       image tag = OFE version, image adds only plug-in + artifacts,
|                          runner settings in the Compose file (AC-6, AC-13, AC-14)
+-- Ofe / CliRun           the released ofe JAR as a separate process
+-- CliPathIT              checks list --json, --verify, assess of all eight fixtures (AC-7..12)
+-- Reports                off-core: signature, structure, record checks; evaluation (AC-10, AC-11)
+-- ServicePathIT          derived image + compose.e2e.yml, job API, compare with CLI (AC-13..15)
+-- TestGateway/TestHttps  gateway key + JWKS + token; HTTPS data server with a test CA

deploy/
+-- derived-image/Dockerfile   FROM ghcr.io/open-fitness-framework/off-engine:0.2.0
+-- compose.e2e.yml            ofe serve (host network) + ofe runner (no network), shared job volume

.github/workflows/ci.yml       + job "Service path (Docker)"
.github/scripts/hadolint       pinned hadolint; .factory/setup.json check "dockerfile"
```

## B) Data Model
The example profile (OFF 0.3 `FitnessProfile`, id `https://open-fitness-framework.org/profiles/inspire-tn-road-routing/1`, version `1`) has five requirements, each with:
- a statement: one of the four pinned definitions and its parameters; the artifacts the parameters pin (the TN Road schema bundle, five codelist snapshots) are all in `artifacts/artifacts.json`;
- a condition: `earl:passed` is written as `eq` boolean `true` (how off-core maps a test result), the codelist values as `eq` decimal `1` and `gte` decimal `0.99` (unit `UNITLESS`, as the definition states);
- generic evidence constraints only: `allowedCoverage: ["complete"]` and `maxAssessmentAgeSeconds: 31536000` (one year);
- a description: what is required, plus the INSPIRE test it corresponds to.

The fixtures: one valid base (10 road links in a chain, 11 road nodes, one FormOfWay, RoadSurfaceCategory, TrafficFlowDirection and AccessRestriction per link, ETRS89, `wfs:FeatureCollection`, `net:inNetwork` void) and seven variants with one change each:

| Fixture | Change |
|---|---|
| `schema-error` | `net:startNode` before `net:endNode` in RoadLink_2 |
| `wrong-direction-code` | the first `inDirection` becomes `…/LinkDirectionValue/forward` |
| `unknown-form-of-way` | `motorway` becomes `motorwya` (1 of 31 descriptive codes → 0.968) |
| `dangling-node` | RoadLink_7's end node points to `#RoadNode_99` |
| `node-within` / `node-beyond` | RoadNode_11 (end of RoadLink_10 only) moved 9 mm / 11 mm north (meridian arc on GRS80) |
| `split` | the base's members in three files (links, nodes, properties), counts adjusted |

Stored in: the repository; byte-exact through `.gitattributes` (`src/test/resources/fixtures/** -text`, `artifacts/** -text`).

## C) Technical Decisions
- **INSPIRE test correspondence from the validation project's own sources.** The descriptions cite the abstract test suite as published in `inspire-eu-validation/data-tn` (TN 3.2 ATS, conformance classes `tn-gml`, `tn-as`, `tn-ro-as`, `tn-ia`, each naming its TG DS-TN Annex A test case) and the Reference Validator's executable test suites in `inspire-eu-validation/ets-repository` (assertion ids such as `tn-as.d.1`). The TN data specification PDF is no longer served at its documented URL, so the Annex A numbers are taken from the ATS tables that cite them. Findings: there is no Reference Validator test for `LinkDirectionValue`, and no test for `startNode`/`endNode`/`element` references (only `MarkerPost.route` and `TransportLinkSet.post`); the descriptions say so.
- **CLI path through the real binary.** `maven-dependency-plugin:copy` puts `off-engine-cli:0.2.0:jar:all` into `target/ofe/ofe.jar` in `pre-integration-test`; the tests run `java -jar` on it. Assertions only on `--json` output, exit codes and the reports (EC-1).
- **Verification and evaluation like off-engine's Appendix A test.** The issuer's public key comes from `ofe keys export-jwks` (CLI) or `/.well-known/jwks.json` (service). `ReportVerifier` checks signature and structure; `SupportedDefinitions.checkRecord` checks each record against its definition (range, required details, indeterminate cases) with the four definitions from the manifest. The `Evaluator` gets a trust policy that trusts exactly that key for the four definitions and the OFE's method (`ofe method --ref`), and evaluates at the report's issue time plus one minute (EC-4).
- **Snapshot ids without `ofe bind`.** `ofe assess` gets `--asset-id`, `--representation-id` and `--snapshot-id` and binds the data itself; the evaluation request uses the report's own subject.
- **Derived image sets the two directory settings.** The released image has no plug-in or artifact directory. The Dockerfile copies the JAR to `/opt/ofe/plugins/` and `artifacts/` to `/opt/ofe/artifacts/` (owned by root, so neither OFE user can change them) and sets `OFE_PLUGIN_DIR` and `OFE_ARTIFACT_DIRS`; nothing else changes (users, entry point, command).
- **Service path with host networking for `ofe serve`.** OFE 0.2.0's job API needs a gateway JWKS (HTTPS, or plain HTTP only on loopback) and downloads data only over HTTPS. The test serves both on the CI runner's loopback; the `ofe` container uses the host network (`OFE_BIND=127.0.0.1`), the runner keeps `network_mode: none`. Runner settings follow off-engine v0.2.0's `deploy/compose.test.yml` (user 10002:10001, read-only root, no capabilities, no tmpfs, 3 GiB, worker heap 512 MiB, `ofe runner --probe`).
- **Test certificates with `keytool`.** The HTTPS CA and server certificate are made by the JDK's `keytool` at test time with a random store password, and the gateway's ES256 key with `KeyPairGenerator`; no new test library and nothing committed.
- **Service path gated by a property.** `ServicePathIT` runs only with `-Dofe.e2e.service=true` (set by the CI job) and is skipped otherwise with a message naming the CI job (EC-3); with the property but no Docker it fails, so the CI job cannot pass by skipping.

## D) Dependencies
- No new libraries. `maven-dependency-plugin` (already managed) copies the `ofe` JAR; JDK `keytool` and `com.sun.net.httpserver` serve the test CA and data.
- off-engine 0.2.0 (`off-engine-spi`, `off-engine-core`, `off-engine-cli:all`) from Maven Central; `ghcr.io/open-fitness-framework/off-engine:0.2.0` from GHCR.

## E) Backend Needed?
No. Test code, fixtures, a profile, a Dockerfile and a Compose file for CI.

## F) Operations
- **New dependencies → health check:** none (nothing is deployed).
- **New state → `state`:** none.
- **New secrets (names only):** none; every key and token of the tests is generated at test time.
- **Feature flag:** none.
- `docs/operations.md`: test environment with the service path, OFE version row, platform check `dockerfile`, runbooks "New OFE release" and "Service path red".

## Decision Log
- **Decision:** host network for the `ofe` service in `compose.e2e.yml` | **Alternative:** a bridge network with `host.docker.internal` | **Trade-off:** the JWKS would then need HTTPS with the test CA in the JVM trust store of the container; host networking keeps the gateway on loopback as OFE allows, Linux runners only (2026-12-08)
- **Decision:** the derived image sets `OFE_PLUGIN_DIR` and `OFE_ARTIFACT_DIRS` | **Alternative:** set them only in the Compose file | **Trade-off:** one more line in the image, but the image works as a README installation example without extra settings (2026-12-08)
- **Decision:** `ServicePathIT` builds the image from a minimal context (the JAR and `artifacts/`) | **Alternative:** the repository root as context | **Trade-off:** `target/` can hold large performance datasets; a minimal context keeps the build fast (2026-12-08)
