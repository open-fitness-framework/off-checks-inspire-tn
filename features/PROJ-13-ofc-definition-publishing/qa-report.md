# QA Report: PROJ-13 Publishing the Definitions to the OFC (#56)

**Spec:** [spec.md](spec.md) · **Design:** [design.md](design.md)
**Tested on:** 2026-12-09 · **Branch:** `factory/56` (PR #57)

## Result
**Production-ready:** Yes, for what can be tested before the merge. The first real publication waits for the human prerequisites of the spec (a deployed OFC, `OFC_BASE_URL`, the environment `ofc` with `OFC_PUBLISHER_TOKEN`).
- Acceptance criteria: 16 of 16 passed (AC-8 and AC-9 checked by the run-check logic and the workflow files; a real release run and a manual run on a released tag need a release and an OFC)
- Bugs: Critical 0 · High 0 · Medium 0 · Low 0 (one found and fixed during the build, see below)

## How it was tested
- **Locally** (Java 21.0.13, Python 3.12): every check of `.factory/setup.json` (format, build = `./mvnw -B verify`, workflows, reproducible, dockerfile, release-config, release-scripts) and `factory-verify`.
- **Stand-in OFC** (`OfcPublishTest`, 13 tests, in every `verify`): the publisher runs as a process, as in the workflow, against an HTTPS stand-in under a base path (`/ofc/`); every request and every answer is checked against the verbatim copy of OFC 0.1.1's `openapi.yaml` (operation exists, required parameters and headers, declared status, required headers with their schemas, media type, JSON Schema of the body). A test with a deliberately broken answer proves the contract check is not vacuous.
- **Real OFC 0.1.1** (`OfcPublishIT`, CI job "Service path (Docker)" on PR #57): the pinned image with PostgreSQL and MinIO, a test gateway with keys generated at test time, an HTTPS front with a test CA generated at test time; three fresh OFC states.
- **Python unit tests** of the publisher (`scripts/release/tests/test_ofc_publish.py`, part of `release-scripts`): release files, attestation call, run check, look-up classification, paging, retries, refusals, redirects, summary, workflow files.

## Acceptance Criteria
- ✅ AC-1: the set is every `.json` file of the release that is an `AssertionDefinition`; the SBOM (JSON too) and every other file are never sent (Python `test_only_definitions_sorted_by_id`; stand-in: exactly four POSTs with the four documents' bytes). The real-OFC test uses the four definitions of the packaged JAR.
- ✅ AC-2: every definition is checked against `SHA256SUMS` and `gh attestation verify <file> --repo open-fitness-framework/off-checks-inspire-tn` before any request; missing `SHA256SUMS`, a listed file missing, a file not listed, a digest mismatch or a refused attestation fail, naming the file (Python tests; stand-in `digestMismatchWithSha256SumsSendsNothing`: zero requests).
- ✅ AC-3: look-up with `GET v1/artifacts?id=…` over all pages, without `Authorization`; own digest = `held`, none = to publish, only others = `collision` (stand-in and real OFC: no look-up carries a token; paging with `cursor` built on the base URL).
- ✅ AC-4: a collision sends nothing, fails, names every colliding id and says the operator must resolve it or the definition needs a new version (stand-in and real OFC: only `GET /v1/artifacts`, the other three ids stay unheld).
- ✅ AC-5: `GET v1/publisher` before the uploads; `401` and `publisher: false` fail with nothing sent; uploads in id order with `Content-Type: application/json`, `Content-Digest: sha-256=:…:` and the token; `201` = stored, `200` = held; all held = nothing sent, token unused (stand-in, real OFC).
- ✅ AC-6: `503` with `Retry-After: 1`, then success (whole publication repeated, already stored ones `held`); give-up after the shortened window with the last code; `409` after the look-up not retried; `422` reports codes and pointers of the violations (stand-in; growing waits 5, 10 … s and HTTP-date `Retry-After` in Python tests).
- ✅ AC-7: summary per definition (id, version, SHA-256, outcome) and result, also in `$GITHUB_STEP_SUMMARY`; second run all `held`, nothing sent; no token and no document content in output (stand-in and Python tests check both; values from the OFC's answers are reduced to one printable line).
- ✅ AC-8: `release.yml` job `ofc` needs `notes`, runs only for mode `release` (never `rehearsal`, `dry-run`), calls `ofc-publish.yml`; without `OFC_BASE_URL` the run check ends successfully with a notice (Python `CheckRun`, `Workflows`). A failure fails the run after everything is published. Visible in a real release run only.
- ✅ AC-9: "Publish to the OFC" by hand: on a branch, a rehearsal tag, a tag without a GitHub Release, a draft/pre-release or without `OFC_BASE_URL` the first job fails with the reason before the environment `ofc` is requested (Python `CheckRun`).
- ✅ AC-10: `secrets.OFC_PUBLISHER_TOKEN` appears once, in the job with `environment: ofc`, only in the publisher step; no other workflow references it; the token goes only to `OFC_BASE_URL` with `GET v1/publisher` and the uploads; non-`https://` or no trailing `/` fails before anything is sent (stand-in: plain HTTP server receives nothing); redirects are not followed; actions pinned to a full SHA with the version; least permissions (`contents: read`, `attestations: read`); `actionlint` green.
- ✅ AC-11: `OfcPublishIT` against `ghcr.io/open-fitness-framework/off-catalogue:0.1.1` in the Docker job: token without the role (failed at `GET v1/publisher`, nothing stored), empty OFC (four `stored`, each downloads byte-identical from `/artifacts/sha256/<hex>`), second run (four `held`, only look-ups), partly filled (two `stored`), another publisher's document (`collision`, nothing sent, the id named). The job runs on every pull request that is not documentation-only.
- ✅ AC-12: the stand-in cases of AC-6 plus digest mismatch and non-HTTPS, all with the contract check.
- ✅ AC-13: `ofc.version` in `pom.xml` is the only pin; `OfcPinTest` fails unless the `openapi.yaml` copy's record names that version and its SHA-256 matches, only one copy exists, and both OFC images in the compose file take their tag from `OFC_VERSION`, which `OfcPublishIT` sets from the pin.
- ✅ AC-14: `docs/operations.md` section 6 names `OFC_PUBLISHER_TOKEN` (environment `ofc`) and `OFC_BASE_URL` (repository variable) instead of the old note; section 11 lists the environment, the variable and the token; section 10 has "Publishing to the OFC" (automatic, by hand, summary, collision, other failures, catching up), renewing the token and "New OFC release".
- ✅ AC-15: README section 2 ("Where to get the definitions"), sections 3 and 6 updated; `CHANGELOG.md` `## [Unreleased]` lists the feature.
- ✅ AC-16: `./mvnw -B verify` green locally (Java 21) and in CI on Java 21 and 25; forbidden-apis and the coverage gates of the main code unchanged (all new code is test code or a script).

## Edge Cases
- ✅ EC-1: without `OFC_BASE_URL` a release run ends with a notice (Python `test_release_run_without_ofc_is_a_notice`, `test_main_writes_outputs_and_notice`).
- ✅ EC-2: expired token or no role → failed at `GET v1/publisher`, nothing sent (stand-in 401 and `publisher: false`; real OFC without role).
- ✅ EC-3: unreachable for the whole window → fails with the last failure (stand-in give-up; Python no-connection test).
- ✅ EC-4: unchanged definitions are `held`, nothing sent (second run).
- ✅ EC-5: nothing is ever withdrawn (no withdrawal call exists in the publisher).
- ✅ EC-6: a parallel run's `200` counts as `held`, a `409` fails that run (stand-in 409; Python 200 handling).
- ✅ EC-7: `422` reports codes and pointers, earlier stored ones stay stored (summary keeps `stored`).
- ✅ EC-8: our digest held by anyone is `held`, nothing sent (classification ignores the publisher).

## Bugs
- Found and fixed during the build: the test CA generated with `keytool` had no key usage; Python on the CI runner verifies certificates strictly (X.509 strict, default from Python 3.13), so the publisher refused the test servers. The test CA now has `keyCertSign, cRLSign`, and the publisher sets strict verification itself on every Python version, so local runs behave like CI.

## Security
- Token: only from the environment, only in the publish job/step, only to `OFC_BASE_URL`, only for `GET v1/publisher` and the uploads, never with look-ups, never printed; redirects not followed (the token never follows a `3xx`).
- HTTPS only, strict certificate verification; no `http://` exception, also not in tests.
- Values from the OFC's answers (problem codes, pointers) are printed as one printable line, bounded in length (no injected workflow commands).
- No key-like material committed: the gateway keys, tokens and TLS material of the tests are generated at test time; the compose file's credentials are recognisable test values as in off-catalogue's own test environment.

## Automated Tests
- Python: 62 tests (`release-scripts`), of which 30 for this feature.
- JUnit: `OfcPublishTest` (13), `OfcPinTest` (3) in every `verify`; `OfcPublishIT` (3, not skipped, 59 s) in the Docker job of PR #57 on commit `d8d7b70`. CI on that commit: Checks (Java 21) and (Java 25), Service path (Docker), the release dry run (build stage, service-path gate, notes section) and the secret scan all green.
