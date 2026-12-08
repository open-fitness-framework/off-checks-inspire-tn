# Changelog

All notable changes to off-checks-inspire-tn. The format follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/); versions follow [Semantic Versioning](https://semver.org/).

## Supported OFE versions

| Plug-in | Minimum OFF Engine (OFE) | Tested with |
|---|---|---|
| 0.1.0 (unreleased) | **0.2.0**, the first OFE release with the plug-in manifest (off-engine PROJ-19) | 0.2.0 |

OFE 0.1.0 is not supported: it reads no plug-in manifest and runs plug-in code in the process that holds the signing key.

## [Unreleased]

### Added
- Four checks for INSPIRE Transport Networks Road datasets in GML 3.2.1: XML schema conformity, codelist conformance, reference resolution and link–node geometry, with their definitions and the vendored TN Road schema bundle and codelist snapshots.
- Example fitness profile `artifacts/profiles/inspire-tn-road-routing-1.json` (routing on a national road network, five requirements) and eight end-to-end fixtures, each breaking at most one requirement (PROJ-9).
- End-to-end tests with the released OFE 0.2.0: the `ofe` CLI in every build, `ofe serve` with the check runner from a derived image (`deploy/derived-image/Dockerfile`, `deploy/compose.e2e.yml`) in CI; reports verified and evaluated with off-core (PROJ-9).

### Changed
- Built against OFE 0.2.0 (`off-engine-spi`, `off-engine-core`) instead of 0.1.0 (PROJ-9).
