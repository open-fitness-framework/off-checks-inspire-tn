# QA Report: PROJ-9 Example Profile, Fixtures and End-to-End Tests with the Released OFE (#41)

**Spec:** [spec.md](spec.md) · **Design:** [design.md](design.md)
**Tested on:** 2026-12-08 · **Commit:** `c01959d` (feature code; this report is committed on top)

## Result
**Production-ready:** Yes
- Acceptance criteria: 18 of 18 passed (AC-18 on Java 21 locally and in the factory, Java 25 in the CI matrix of the PR; AC-13 to AC-16 in the CI job `Service path (Docker)`, because the factory has no Docker daemon)
- Bugs: Critical 0 · High 0 · Medium 0 · Low 0 (one defect found and fixed during the build, see below)

## Acceptance Criteria
- ✅ AC-1: `artifacts/profiles/inspire-tn-road-routing-1.json` reads as a valid OFF 0.3 `FitnessProfile` with off-core (no violations), id `…/profiles/inspire-tn-road-routing/1`, a routing purpose and exactly the five requirements with the statements and conditions of the table; off-core's `checkRequirements` accepts every statement against the four definitions (ExampleProfileTest).
- ✅ AC-2: every definition is in `PinnedDefinitions.MAIN`; the six pinned artifacts (TN Road schema bundle, five codelist snapshots) and the profile itself are in `artifacts/artifacts.json`, each digest equal to its file; evidence constraints only `allowedCoverage: ["complete"]` and `maxAssessmentAgeSeconds: 31536000`, no issuer, method or access constraint (ExampleProfileTest).
- ✅ AC-3: each description says what is required and cites the TN ATS test case (inspire-eu-validation/data-tn, with its TG DS-TN Annex A number) and the Reference Validator assertion (inspire-eu-validation/ets-repository), or says there is none (references; LinkDirectionValue has no Reference Validator test either). Each citation was checked against those sources; the test asserts the identifiers.
- ✅ AC-4: eight snapshots (valid base and seven variants), 10 road links, 11 road nodes, 40 network properties, EPSG 4258, `wfs:FeatureCollection`; `E2eFixturesTest` rebuilds every variant from the base and compares byte by byte (9 mm / 11 mm checked as a GRS80 meridian arc); `.gitattributes` keeps `src/test/resources/fixtures/**` byte-exact.
- ✅ AC-5: through the released `ofe` and off-core: `valid`, `node-within`, `split` FIT; each other fixture NOT_FIT with exactly its requirement FAIL and the four others PASS; `dangling-node` keeps `earl:passed` with `LINKS_NOT_ASSESSABLE` on the topology record (CliPathIT). Values seen: `unknown-form-of-way` 0.968, `wrong-direction-code` 0.95.
- ✅ AC-6: `off-engine-spi`, `off-engine-core` and `off-engine-cli:all` at 0.2.0 (no snapshot, enforcer), image tag 0.2.0 (DerivedImageTest compares it with the POM); minimum version in `docs/stack.md` and the new `CHANGELOG.md`; PROJ-3's tests (PluginJarIT, EngineHarnessIT, manifest consistency) pass on 0.2.0.
- ✅ AC-7: `ofe checks list --plugin-dir <dir> --json` exits 0 and lists the four plug-in checks with ids, versions and definitions equal to the manifest, and the JAR name and SHA-256 (CliPathIT).
- ✅ AC-8: `ofe checks list --verify --plugin-dir <dir>` exits 0 (CliPathIT).
- ✅ AC-9: `ofe assess` with the profile, plug-in directory, `artifacts/` and a key from `ofe keys generate` exits 0 for all eight fixtures and writes a signed report with five records in profile order, each with the requirement's definition and parameters (CliPathIT).
- ✅ AC-10: every report verifies with off-core's `ReportVerifier` (signature with the JWKS key, structure) and every record passes `SupportedDefinitions.checkRecord` against its definition (Reports).
- ✅ AC-11: off-core's `Evaluator` with a trust policy that trusts exactly the generated key, the four definitions and the OFE's method, evaluated one minute after issue, gives the decisions of AC-5 (CliPathIT, ServicePathIT).
- ✅ AC-12: `CliPathIT` runs in every `./mvnw -B verify`; the JAR is copied from Maven Central by `maven-dependency-plugin` into `target/ofe/ofe.jar` and started with `java -jar`.
- ✅ AC-13: `deploy/derived-image/Dockerfile` is `FROM ghcr.io/open-fitness-framework/off-engine:0.2.0`, copies the JAR into `/opt/ofe/plugins` and `artifacts/` into `/opt/ofe/artifacts` and names them with `OFE_PLUGIN_DIR` / `OFE_ARTIFACT_DIRS`; nothing else. `.github/scripts/hadolint` (pinned 2.12.0, `--failure-threshold error`) is the new `dockerfile` check and passes. In CI the running OFE lists the four plug-in checks with the JAR's SHA-256.
- ✅ AC-14: `deploy/compose.e2e.yml` starts `ofe serve` and `ofe runner` from the derived image; runner as 10002:10001, `network_mode: none`, read-only root, no capabilities, no tmpfs, no secrets, shared job volume, worker heap 512 MiB as in off-engine v0.2.0; signing key generated at container start. In CI `/readyz` answered 200; runner log `runner.plugins_verified jars=1`, same registry digest on both sides.
- ✅ AC-15: in CI (`ServicePathIT`, 2 tests, 0 skipped) `valid` and `dangling-node` assessed through the job API succeed, their reports verify and evaluate as in AC-10/AC-11, and their records equal the CLI path's without ids.
- ✅ AC-16: job `Service path (Docker)` in `.github/workflows/ci.yml` on every PR and push to `main`, with the same documentation-only skip as the checks jobs; green on PR #42.
- ✅ AC-17: `docs/PRD.md` and `docs/briefing.md` already state the criterion in the required words (written with the spec); unchanged.
- ✅ AC-18: `./mvnw -B verify` green on Java 21 with the CLI path in it; all checks of `.factory/setup.json` green (factory-verify); JaCoCo and forbidden-apis unchanged for the main code (no main code changed). Java 25 runs in the CI matrix.

## Edge Cases
- ✅ EC-1: the tests read only `--json`, exit codes and reports.
- ✅ EC-2: the image for 0.2.0 is on GHCR (pulled in CI); no fallback version exists in the code.
- ✅ EC-3: without `-Dofe.e2e.service=true` `ServicePathIT` is skipped with a message that names the CI job (seen in the local build); with it and without Docker it fails instead of skipping.
- ✅ EC-4: the evaluation time is the report's issue time plus one minute, so the one-year maximum age never expires.
- ✅ EC-5: no newer OFE release than 0.2.0 at build time.
- ✅ EC-6: the released OFE accepted the plug-in on both paths (`--verify`, the runner's verification worker); no change to the plug-in or PROJ-3's test was needed.
- ✅ EC-7: `split` (three files, `#id` references) passes references and link–node geometry with `fragmentScope` `snapshot`.

## Bugs
- Found and fixed during the build: the first derived image used `COPY --chmod=0444` for the JAR. BuildKit applies the mode to the directory it creates as well, so `/opt/ofe/plugins` had no execute bit, both OFE processes saw no JAR (`jars: 0`) and every statement became "check missing". Fixed by dropping `--chmod` (root ownership already keeps the files read-only for the OFE users); `DerivedImageTest` forbids `--chmod` in the Dockerfile's instructions, and `ServicePathIT` now checks that the running OFE lists the four plug-in checks.

## Security
- No key, certificate or token is committed: the OFE signing keys (`ofe keys generate`, at test time and at container start), the trust policy, the gateway ES256 key, its JWKS and token (JDK `KeyPairGenerator`, `Signature`) and the HTTPS CA and server certificate (`keytool`, random store password, temporary folder) are generated at test time. gitleaks green.
- `deploy/` holds only test values; the runner has no network and no secrets. The `ofe` service uses the host network only in the CI test (to reach the test gateway and data server on loopback) and binds to 127.0.0.1.
- The service path runs without a plug-in allowlist; `checks.allowlist_missing` is logged as expected (spec, Out of Scope).
- Main code unchanged; forbidden-apis still holds for it. Test code starts processes (`ofe`, `keytool`, `docker`), which the stack allows.

## Automated Tests
- Unit: E2eFixturesTest (8), ExampleProfileTest (10), DerivedImageTest (3)
- Integration: CliPathIT (10, released `ofe` 0.2.0 JAR), ServicePathIT (2, CI job `Service path (Docker)`)
- Whole build: `./mvnw -B verify` green (74 integration tests incl. PerformanceScaledIT)
