# Design: PROJ-13 Publishing the Definitions to the OFC

**Spec:** [spec.md](spec.md) · **Built on:** PROJ-12 (release workflow, GitHub Release files, `SHA256SUMS`, attestations), PROJ-9 (CI job "Service path (Docker)"), OFF Catalogue (OFC) **0.1.1** (`openapi.yaml` of that tag)

## In one paragraph

A small publisher program, `scripts/release/ofc_publish.py` (Python standard library only, like the other release scripts), takes the files of a GitHub Release, picks out the definition documents, checks each against `SHA256SUMS` and its build provenance attestation, asks the OFC (without the token) which digests it holds under each id, and only if nothing collides checks the token and uploads what is missing. A new workflow, "Publish to the OFC" (`.github/workflows/ofc-publish.yml`), runs it: called by `release.yml` after the notes job of a real release, or started by hand on a release tag. It is tested twice: in every `./mvnw -B verify` against a stand-in OFC whose every answer is checked against a pinned copy of OFC 0.1.1's `openapi.yaml`, and in the CI job with Docker against the real OFC 0.1.1 image.

## A) Components

```
Release run (tag vX.Y.Z)                                 "Publish to the OFC" by hand (tag vX.Y.Z)
  build → gates → publish → notes                                     │
                              │                                       │
                              └── job "ofc" ── calls ──► .github/workflows/ofc-publish.yml
                                                          │
                                   job "Check the run" (no environment, no secret)
                                   │  tag is vX.Y.Z, its GitHub Release exists and is not a pre-release
                                   │  OFC_BASE_URL set? release run: no → notice, success; by hand: no → fail
                                   │  OFC_BASE_URL is https:// and ends with /
                                   │
                                   job "Publish" (environment ofc, the only reference to OFC_PUBLISHER_TOKEN)
                                      gh release download vX.Y.Z (the .json files and SHA256SUMS)
                                      scripts/release/ofc_publish.py
                                        1. release files: definition documents (type AssertionDefinition),
                                           each against SHA256SUMS and `gh attestation verify`  → else fail, nothing sent
                                        2. look-up, no token: GET v1/artifacts?id=… (all pages) per definition
                                           held / to publish / collision                         → collision: fail, nothing sent
                                        3. only if something is to publish: GET v1/publisher with the token
                                           401/403 or publisher=false                            → fail, nothing sent
                                        4. POST v1/definitions per missing definition, in id order,
                                           Content-Type application/json, Content-Digest sha-256, the token
                                           201 stored · 200 held
                                        transient (no connection, timeout, 5xx, 429): steps 2–4 again after a
                                        growing wait or Retry-After, until 10 minutes have passed
                                        permanent (401, 403, 409, 422, other 4xx, a redirect): stop at once
                                        summary table → job summary and log (never the token or a document)
```

| Part | What it is | Spec |
|---|---|---|
| `scripts/release/ofc_publish.py` | the publisher (sub-commands `check-run` for the first job and `publish`); Python standard library only; no redirects are followed, HTTPS only; the token is read from the environment (`OFC_PUBLISHER_TOKEN`), never from an argument | AC-1 to AC-7, AC-10 |
| `.github/workflows/ofc-publish.yml` | "Publish to the OFC": `workflow_call` (input `version`) and `workflow_dispatch`; two jobs as above, the first runs `ofc_publish.py check-run`; actions pinned to a full SHA; `contents: read`, plus `attestations: read` for the publish job | AC-8 to AC-10 |
| `.github/workflows/release.yml` | new job `ofc` after `notes`, only when the mode is `release` (never `rehearsal` or `dry-run`); calls the workflow above | AC-8 |
| `src/test/resources/ofc/openapi-0.1.1.yaml` + `openapi.source.json` | the verbatim copy of off-catalogue `v0.1.1`'s `openapi.yaml` and its record (version, URL, SHA-256) | AC-12, AC-13 |
| `src/test/resources/ofc/compose.yml` | the OFC test environment for the real-OFC test: PostgreSQL, MinIO with its bucket step, `ofc migrate`, `ofc serve` from `ghcr.io/open-fitness-framework/off-catalogue:${OFC_VERSION}` as off-catalogue's `deploy/compose.test.yml` does; the gateway JWKS comes from the test on the runner (`host.docker.internal`, on the fetch allowlist) | AC-11 |
| `pom.xml`: property `ofc.version` (`0.1.1`) | the one place the OFC version is pinned; handed to the tests as a system property | AC-13 |
| tests, package `…tn.ofc` (test code only) | `OfcPublishTest` (stand-in, every `verify`), `OfcStandIn` (HTTPS stand-in that records requests and checks every request and answer with `OpenApiContract`), `OpenApiContract` (reads the pinned `openapi.yaml`, resolves `$ref`s, validates bodies with the JSON Schema validator off-core already brings), `OfcPinTest` (AC-13), `OfcPublishIT` (real OFC, only with `-Dofe.e2e.service=true`), `OfcHttpsFront` (HTTPS in front of the OFC for the real-OFC test), `Publisher` (runs the script as a process) | AC-11 to AC-13 |
| `scripts/release/tests/test_ofc_publish.py` | Python unit tests of the publisher's pure parts (release files, classification, Retry-After, URL rule, summary), run by the existing `release-scripts` check | AC-1 to AC-7 |
| `docs/operations.md`, `README.md`, `CHANGELOG.md`, `docs/stack.md` | names, one-time steps, runbooks; the profile authors' section; the changelog line | AC-14, AC-15 |

## B) Data Model

Nothing is stored by this repository. The publisher keeps, per run and only in memory, one row per definition: id, version, file, SHA-256, outcome (`held`, `stored`, `collision`, `not sent`). The OFC is the only place where anything ends up, and it never changes a stored version.

## C) Technical Decisions

- **The publisher is a Python script, not Java code in the plug-in:** the release scripts of PROJ-12 already are Python (standard library only, no install step at release time), and code that talks to the network must stay outside the plug-in's main code, where forbidden-apis and the coverage gates keep applying unchanged (AC-16).
- **The set is "every `.json` file of the GitHub Release that is an `AssertionDefinition`":** the same rule the release notes section uses (PROJ-12). The SBOM is JSON too, but not a definition, so it is never sent; the profile and the archive are not single `.json` assets at all.
- **Attestations are checked by calling `gh attestation verify <file> --repo open-fitness-framework/off-checks-inspire-tn`:** exactly the call the spec names. The script takes the `gh` command as an option so that tests can stand in for it (one stub that accepts, one that refuses a named file); the workflow always uses the real `gh`.
- **Look-up with `GET v1/artifacts?id=…`, all pages:** it lists every ref held under exactly the id, whoever published it, including withdrawn refs. Our digest among them is `held` (also when withdrawn: the bytes are there and resolvable); none is "to publish"; only other digests is a `collision`. The next page is requested with the cursor from `next`, built on `OFC_BASE_URL`, so a base URL with a path prefix keeps working.
- **The token is checked only when something is to send:** a second run of the same version sends nothing and never uses the token (AC-5, AC-7). OFC 0.1.1 answers a valid token without the publisher role with `200` and `publisher: false`; that fails the run like a `403` (assumption confirmed in the check).
- **Retries restart the whole publication:** look-up, token check and the remaining uploads. Already stored definitions are then `held`, so nothing is sent twice. Waits grow (5, 10, 20, 40, 60 s, then 60 s); a `Retry-After` in seconds or as an HTTP date is honoured. A wait that would end after the window fails the run at once with the last code. The window (600 s) can be shortened by an option for the tests only.
- **No redirects:** a `3xx` is a permanent failure. Python's default would follow it and carry the `Authorization` header to wherever it points; AC-10 allows the token only to `OFC_BASE_URL`.
- **HTTPS only, also in tests:** the script refuses a base URL that is not `https://…/`. The tests serve HTTPS with a CA generated at test time (as PROJ-9's `TestHttps` does) and hand it to the script through `SSL_CERT_FILE`. The real OFC test environment serves plain HTTP, so the test puts a small HTTPS front (in the test JVM) in front of it; the front also records what was sent, which proves "nothing sent".
- **The stand-in is checked against the contract, both ways:** every request the publisher sends must be an operation of the pinned `openapi.yaml` with its required parameters and headers, and every answer the stand-in gives must be a status that operation declares, with the declared headers and a body valid against the declared schema. The validator is the JSON Schema library off-core already brings (`com.networknt:json-schema-validator`), and the YAML is read with Jackson's YAML module that off-engine-core already brings; both are already on the test class path at the versions the OFF libraries bring, so no dependency is added.
- **The real-OFC test joins the existing Docker job:** `OfcPublishIT` runs only with `-Dofe.e2e.service=true`, the switch of the CI job "Service path (Docker)", which therefore lists it in `-Dit.test`. It needs three fresh OFC states (empty, partly filled, collision); it restarts the compose project with its volumes between them. The release gate `service-path` does not run it: the OFC is not part of the release's checks.
- **The gateway of the real-OFC test** is PROJ-9's `TestGateway`, extended by an issuer, an audience, a role list and a bind address: the OFC container reaches the runner as `host.docker.internal`; ES256 keys generated at test time, three tokens (our publisher, another publisher, a token without the role).
- **The OFC version lives in `pom.xml` only** (`ofc.version`); the compose file takes the image tag from the test, and `OfcPinTest` fails when the copy of `openapi.yaml` is not that version's (record version and SHA-256) or the compose file names an image tag of its own.
- **Workflow shape:** a reusable workflow in this repository, called from `release.yml` and started by hand; a separate first job without environment checks the ref, the release and `OFC_BASE_URL`, so that a manual run on a branch fails with a reason before the environment `ofc` (limited to tags `v*`) is even requested. Environment secrets reach the job of a called workflow that names the environment; `release.yml` passes no secret.

## D) Dependencies

- No new runtime dependency; nothing is added to the plug-in JAR.
- Test scope, already in the dependency tree through off-core and off-engine-core, not added: `tools.jackson.dataformat:jackson-dataformat-yaml` (read `openapi.yaml`), `com.networknt:json-schema-validator` (validate the stand-in's answers).
- External at test time: the image `ghcr.io/open-fitness-framework/off-catalogue:0.1.1`, `postgres:19-alpine` and the MinIO image off-catalogue's test environment uses, by its tag `cgr.dev/chainguard/minio:latest-dev` (since 2026-12-09 without a digest: Chainguard's free images serve only their newest build).

## E) Backend Needed?

No. The publisher is a release-time script; the OFC is an external service.

## F) Operations

- **New dependencies → health check:** none (no service of ours; the OFC is used only at release time).
- **New state → `state`:** none.
- **New secrets (names only):** `OFC_PUBLISHER_TOKEN` (environment `ofc`); variable `OFC_BASE_URL` (repository variable, not a secret).
- **Feature flag:** none; the job runs only when `OFC_BASE_URL` is set.

## Decision Log

- **Decision:** Python publisher in `scripts/release/` | **Alternative:** a Java tool in its own source tree, or code in the test sources run with Maven at release time | **Trade-off:** two languages in the tests (JUnit starts the script), but no build or download at release time, and the plug-in's main code stays free of network code (2026-12-09)
- **Decision:** stand-in answers validated against the pinned `openapi.yaml` with a JSON Schema validator | **Alternative:** hand-written answers checked only by review | **Trade-off:** a small contract helper in the tests, but a changed OFC contract fails the build when the pin moves (2026-12-09)
- **Decision:** HTTPS front in the test JVM for the real OFC | **Alternative:** allow `http://` for loopback in the publisher | **Trade-off:** a little more test code, but the HTTPS-only rule has no exception (2026-12-09)
- **Decision:** three OFC states by restarting the compose project | **Alternative:** three projects in parallel, or deleting rows in the database | **Trade-off:** about a minute more in the Docker job, but no knowledge of the OFC's tables (2026-12-09)
- **Decision:** withdrawn ref with our digest counts as `held` | **Alternative:** publish again | **Trade-off:** publishing the same bytes would not undo the withdrawal anyway (OFC contract); the definition stays resolvable (2026-12-09)
