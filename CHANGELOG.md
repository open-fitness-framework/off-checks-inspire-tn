# Changelog

All notable changes to off-checks-inspire-tn. The format follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/); versions follow [Semantic Versioning](https://semver.org/).

## Supported OFE versions

| Plug-in | Minimum OFF Engine (OFE) | Tested with |
|---|---|---|
| 0.1.2 (unreleased) | **0.3.0** | 0.3.0 |
| 0.1.1 | **0.3.0**: with the check runner, every statement gets its full check timeout, and check workers run with the optimizing JIT compiler ([off-engine #97](https://github.com/open-fitness-framework/off-engine/issues/97), [#98](https://github.com/open-fitness-framework/off-engine/issues/98)) | 0.3.0 |
| 0.1.0 | **0.2.0**, the first OFE release with the plug-in manifest (off-engine PROJ-19) | 0.2.0 |

For OFE 0.2.x use plug-in 0.1.0. OFE 0.1.0 is not supported: it reads no plug-in manifest and runs plug-in code in the process that holds the signing key.

## [Unreleased]

## [0.1.1] - 2026-12-28

### Added
- Each release has a check pack descriptor, `off-deploy-pack.json`, so that a stack run with [off-deploy](https://github.com/open-fitness-framework/off-deploy) installs the plug-in, its artifacts, its definitions and the example profile with `off-deploy pack install` ([#75](https://github.com/open-fitness-framework/off-checks-inspire-tn/issues/75)).

### Changed
- Built and tested against OFE 0.3.0 instead of 0.2.0, which is now the minimum: with the check runner, a job's deadline follows the runner's settings, so every statement gets its full check timeout however the containers are sized, and check workers run with the optimizing JIT compiler ([off-engine #97](https://github.com/open-fitness-framework/off-engine/issues/97), [#98](https://github.com/open-fitness-framework/off-engine/issues/98)). For OFE 0.2.x use plug-in 0.1.0.
- `deploy/compose.yml` runs OFE 0.3.0 and limits only the runner to two statements at once (`OFE_CHECK_PARALLELISM: "2"`); the `ofe` service no longer needs the limit, as its own value has no effect on remote jobs since OFE 0.3.0 (PROJ-15).
- `NOTICE` records the reuse terms of the ISO 19139 schemas (© ISO; redistributed unmodified only so that the checks can validate offline) and of the INSPIRE registry codelists (CC BY 4.0, © European Union); the release notes no longer say that they are being clarified (PROJ-5, PROJ-6).
- The performance job judges the in-process memory by the peak live heap (what the checks keep alive, taken after full garbage collections) at 80 % of `checkWorkerMaxHeap` in `deploy/compose.yml`, instead of the container peak, which in-process follows the JVM's 1.5 GiB heap limit and is now shown without a mark; the summary, `results.json` and the release notes show both figures with their labels (PROJ-16).

### Fixed
- The documented commands that verify a download, and the check before definitions are published to the OFC, name the repository whose workflow signs the release files (`--signer-repo thorsten-reitz/factory-pipelines`). Without it, `gh attestation verify` refused every file except `SHA256SUMS`, also those of 0.1.0 ([#76](https://github.com/open-fitness-framework/off-checks-inspire-tn/issues/76)).

## [0.1.0] - 2026-12-09

### Added
- Four checks for INSPIRE Transport Networks Road datasets in GML 3.2.1: XML schema conformity, codelist conformance, reference resolution and link–node geometry, with their definitions and the vendored TN Road schema bundle and codelist snapshots.
- Example fitness profile `artifacts/profiles/inspire-tn-road-routing-1.json` (routing on a national road network, five requirements) and eight end-to-end fixtures, each breaking at most one requirement (PROJ-9).
- End-to-end tests with the released OFE 0.2.0: the `ofe` CLI in every build, `ofe serve` with the check runner from a derived image (`deploy/derived-image/Dockerfile`, `deploy/compose.e2e.yml`) in CI; reports verified and evaluated with off-core (PROJ-9).
- The README as the template guide for profile authors, operators and plug-in authors, in eleven sections; its runnable commands, links and walk-through names are tested in every build (PROJ-11).
- Operator example `deploy/compose.yml`: `ofe serve` and `ofe runner` from the released OFE 0.2.0 image with the plug-in and artifact directories mounted read-only, the plug-in allowlist, the signing key as a Compose secret and the runner sized for one check worker; started in CI (PROJ-11).

- Release to Maven Central and GitHub Releases on the release component of factory-pipelines v0.4.0: one tag and one approval; the service path and the full performance run in both layouts as gates; the GitHub Release has the plug-in JAR, a ready artifacts archive, the four definitions, the SBOM and `SHA256SUMS`, each attested; the release notes list the definitions, pinned artifacts and the release's own performance figures. Released definitions are recorded and never change (PROJ-12).
- Each release publishes its four definitions to the OFF Catalogue (OFC) once one is configured (repository variable `OFC_BASE_URL`, token in the environment `ofc`), and the workflow "Publish to the OFC" publishes any released version by hand: taken from the GitHub Release and checked against `SHA256SUMS` and the attestations, looked up first, nothing sent on a collision, only missing definitions uploaded; tested against a stand-in checked against OFC 0.1.1's `openapi.yaml` and against the OFC 0.1.1 image (PROJ-13).
- The performance job also runs the design target as one job through `ofe serve` and the check runner of `deploy/compose.yml` (the runner layout), side by side with the in-process run; both layouts run at the small size on every pull request (PROJ-15).

### Changed
- The plug-in manifest and the checks take their version from `pom.xml` at build time (PROJ-12).
- `deploy/compose.yml` runs at most two statements at once in both services (`OFE_CHECK_PARALLELISM: "2"`), the measured setting for its 1 GiB check worker (PROJ-15).
- Built against OFE 0.2.0 (`off-engine-spi`, `off-engine-core`) instead of 0.1.0 (PROJ-9).
- `README.md` is no longer a documentation-only change in CI (PROJ-11).
