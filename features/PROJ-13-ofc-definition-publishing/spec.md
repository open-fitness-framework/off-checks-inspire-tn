# PROJ-13: Publishing the Definitions to the OFC

**Status:** Planned
**Created:** 2026-12-09

## Dependencies
- PROJ-12 (release): the release workflow this feature extends, the GitHub Release with the four definition documents, `SHA256SUMS` and build provenance attestations, the notes job, and the pattern of a GitHub environment limited to tags `v*`
- PROJ-9 (example profile and end-to-end tests): the CI job with Docker ("Service path (Docker)") that the tests against a real OFC join
- External: the OFF Catalogue (OFC, `open-fitness-framework/off-catalogue`) **0.1.1**, image `ghcr.io/open-fitness-framework/off-catalogue:0.1.1`: its PROJ-4 (public look-up of the digests held under an id), PROJ-5 (gateway token, publisher role, `GET /v1/publisher`, id ownership) and PROJ-6 (`POST /v1/definitions`: validation with off-core, immutable versions), with its `openapi.yaml` and its test environment `deploy/compose.test.yml`
- Follows off-engine PROJ-18 (publishing the OFE's own artifacts): the same look-up first, collision rule and transient/permanent failures

## Prerequisites (human)
Needed before the first real publication, not for building this feature: the tests run against an OFC started in CI. No OFC is deployed yet; it runs only as part of the combined OFE + OFC + OVA deployment (off-catalogue `docs/operations.md`).
- [ ] A deployed OFC reachable over HTTPS, and its base URL as the repository variable `OFC_BASE_URL` (ending with `/`)
- [ ] GitHub environment `ofc`, deployments limited to tags `v*`, no required reviewer, holding the secret `OFC_PUBLISHER_TOKEN`: a gateway token of that OFC with the publisher role, for the OFF project's publisher identity (the one that publishes off-engine's artifacts)

## User Stories
- As a profile author, I want the definitions my profile pins to be in the OFC, under their ids and digests, so that the OFC accepts my profile and evaluators can resolve its requirements.
- As an evaluator or consumer of reports, I want to resolve the definition a report's record pins from the OFC, so that I can read what was assessed without downloading the plug-in.
- As the maintainer, I want every release to publish its definitions to the OFC by itself once an OFC is configured, and to publish any released version by hand, so that I never have to remember it and can catch up after a failure.
- As the maintainer, I want a publication never to put our document under an id that holds something else, and to send nothing when it would, so that a collision is reported, not mixed.

## Out of Scope
- The example profile: it is an example to adapt; profile authors publish their own profiles
- The INSPIRE schema bundle, the codelist snapshots and the file lists: their reuse terms are not yet confirmed (`NOTICE`), and publishing them is redistribution; a separate spec once the terms are confirmed. *Update 2026-12-09:* the terms are recorded in `NOTICE`. The ISO 19139 schemas in the bundle may be redistributed only as required to implement the standard, which covers the plug-in's own distribution but not another copy at a new URL: that spec leaves them out of what it publishes to the OFC, or gets ISO's written permission first. The other groups of the bundle and the codelists can go with their notices and attribution (`docs/operations.md` section 8)
- Reports: issuers publish their reports with the OFE (`ofe publish`, off-engine PROJ-17)
- Withdrawing or deleting definitions in the OFC; a definition dropped from a later release stays there for the reports that pin it
- Resolving a collision: the OFC operator's job (`ofc ownership reassign`)
- Deploying an OFC or its gateway and issuing tokens (the combined deployment project)
- Publishing during rehearsals (`vX.Y.Z-rc.N`) and dry runs
- Changes to the release component of factory-pipelines

## Acceptance Criteria

**What is published**
- [ ] AC-1: Given a released version `X.Y.Z`, then the publication's set is exactly the definition documents attached to the GitHub Release `vX.Y.Z` (for 0.1.0 the four with the ids `https://open-fitness-framework.org/defs/xml-schema-conformity/1.0`, `…/codelist-conformance/1.0`, `…/xml-reference-resolution/1.0` and `…/inspire-tn/link-node-geometry/1.0`), each with its released bytes; nothing else is sent to the OFC: no profile, schema bundle, codelist or other artifact.
- [ ] AC-2: Given the GitHub Release's files, then before the OFC is contacted, each definition document is checked against the release's `SHA256SUMS` and its build provenance attestation (`gh attestation verify <file> --repo open-fitness-framework/off-checks-inspire-tn --signer-repo thorsten-reitz/factory-pipelines`); a missing file, a digest mismatch or a missing attestation fails the run, naming the file, and nothing is sent.

**The collision rule**
- [ ] AC-3: Given the set, then for every definition the publication first looks up which digests the OFC holds under its id, with the OFC's public read endpoint and without the token: held with the definition's own digest counts as `held`, whoever published it; an id the OFC does not hold is to be published; an id held only with other digests is a `collision`.
- [ ] AC-4: Given at least one collision, then nothing of the set is sent, the run fails, and the summary names every colliding id and says that the OFC operator has to resolve it or the definition needs a new version.
- [ ] AC-5: Given no collision and at least one definition to publish, then the token is checked first with `GET <OFC_BASE_URL>v1/publisher`; a `401` or `403` fails the run with the reason and nothing is sent. Then each definition still to publish is sent with `POST <OFC_BASE_URL>v1/definitions`, `Content-Type: application/json`, a `Content-Digest` with its SHA-256 and the token, in the order of their ids; `201` counts as `stored`, `200` as `held`. When every definition is `held` or `stored`, the publication succeeds; when all were `held` already, nothing is sent and the token is not used.
- [ ] AC-6: Given a transient failure (no connection, a timeout, a `5xx`, or a `429` or `503`, with or without `Retry-After`), then the whole publication (AC-3 to AC-5) is repeated with growing waits, honouring `Retry-After`, until 10 minutes have passed since it started; then the run fails with the last code. Given a permanent failure (`401`, `403`, `409`, `422` or another `4xx`), then the publication stops at once, keeps what was already stored, and fails with the OFC's problem code and, for `422`, the codes and pointers of off-core's violations.
- [ ] AC-7: Given a publication, then its summary lists each definition with id, version, digest and outcome (`held`, `stored`, `collision` or `not sent`) and the overall result; a second publication of the same version lists every definition as `held` and sends nothing. No log line or summary contains the token or a document's content.

**When it runs**
- [ ] AC-8: Given a release run for a tag `vX.Y.Z` whose publication succeeded (PROJ-12 AC-11, AC-12), then after the notes job a job publishes the version's definitions in the environment `ofc`, when the repository variable `OFC_BASE_URL` is set; without it the job ends successfully with a notice that no OFC is configured and nothing was published. A rehearsal (`vX.Y.Z-rc.N`) or a dry run never runs it. A failure of this job fails the run but changes nothing the release published.
- [ ] AC-9: Given the workflow "Publish to the OFC" started by hand on a tag `vX.Y.Z` that has a GitHub Release, then it publishes that version's definitions with the same rules (AC-1 to AC-7). Started on anything else (a branch, a rehearsal tag, a tag without a GitHub Release) or without `OFC_BASE_URL`, it fails before contacting the OFC, saying why.
- [ ] AC-10: Given the workflows, then `OFC_PUBLISHER_TOKEN` is held only in the environment `ofc`, referenced only by the job that publishes, and sent only to `OFC_BASE_URL` with `GET v1/publisher` and the uploads, never with the look-ups; an `OFC_BASE_URL` that is not an `https://` URL ending with `/` fails the run before anything is sent; every third-party action is pinned to a full commit SHA with the version as a comment, each job has the least permissions it needs, and `actionlint` passes.

**Tests**
- [ ] AC-11: Given the CI job with Docker, then it starts the pinned OFC image (0.1.1) with PostgreSQL and MinIO as the OFC's test environment does, and a test gateway whose keys are generated at test time, and runs the publication against it with the four definitions of the build; it covers: an empty OFC (four `stored`), a second run (four `held`, nothing sent), a partly filled OFC (only the missing ones `stored`), another publisher's document under one of the ids (`collision`, nothing sent, the id named), and a token without the publisher role (failed at `GET v1/publisher`, nothing sent); every stored definition downloads byte-identical from the OFC. A pull request that is not documentation-only runs it.
- [ ] AC-12: Given `./mvnw -B verify`, then the publication is tested against a stand-in OFC whose answers are checked against a pinned copy of the pinned OFC version's `openapi.yaml`: a `503` with `Retry-After` and then success; giving up when the retry window has passed (with a shortened window in the test); a `409` after the look-up (not retried, failed); a `422` with violations (their codes and pointers reported); a release file whose digest does not match `SHA256SUMS` (nothing sent); and an `OFC_BASE_URL` that is not HTTPS (nothing sent).
- [ ] AC-13: Given the repository, then the OFC version is pinned in one place, and a test fails when the image of AC-11 and the copy of `openapi.yaml` of AC-12 are not of that version.

**Documents**
- [ ] AC-14: Given `docs/operations.md`, then section 6 names `OFC_PUBLISHER_TOKEN` (environment `ofc`) and `OFC_BASE_URL` (repository variable), replacing the note that this spec decides the credential's name; the one-time steps list the environment `ofc`, the variable and the token; the runbooks describe publishing to the OFC (automatic after a release, by hand for a tag, reading the summary, a collision, catching up after a failure), renewing the token, and "New OFC release" (raising the pinned OFC version).
- [ ] AC-15: Given `README.md`, then the section for profile authors says that each release's definitions are published to the OFC under their ids and digests once an OFC is configured, and that they are always attached to the GitHub Release; given `CHANGELOG.md`, then `## [Unreleased]` lists this feature.
- [ ] AC-16: Given `./mvnw -B verify` on Java 21 and 25, then every check in `.factory/setup.json` is green, and the coverage gates and forbidden-apis still hold for the main code.

## Edge Cases
- EC-1: `OFC_BASE_URL` is not set when a release runs → the publishing job ends successfully with its notice; the release is complete. After an OFC is configured, the maintainer publishes earlier versions by hand (AC-9).
- EC-2: The token has expired or lacks the publisher role → the run fails at `GET v1/publisher`, nothing is sent; renew the token and run again.
- EC-3: The OFC stays unreachable for the whole retry window → the run fails after 10 minutes; the release stays published; publish by hand later.
- EC-4: A later release ships unchanged definitions → they are `held`, nothing is sent. A new definition version has a new id → it is published as a new id, and the publisher becomes its owner.
- EC-5: A definition is dropped from a later release (with a `CHANGELOG.md` note, PROJ-12 AC-14) → nothing is withdrawn from the OFC.
- EC-6: The automatic and a manual publication run at the same time → both may find an id not held; one stores it, the other gets `200` (same bytes) or a `409`, which fails that run; running it again lists the definition as `held`.
- EC-7: The OFC refuses a definition with `422` (its off-core reads it differently) → the run fails with the violation codes and pointers; what was stored before it stays.
- EC-8: An id is held with our digest by another publisher → `held`; nothing is sent for it, and its ownership stays as it is.

## Technical Requirements (optional)
- The OFC contract is that of off-catalogue 0.1.1 (`openapi.yaml`); the look-up uses its public read endpoints, the token is used only for `GET v1/publisher` and the uploads.
- Network access only at release time and in the publishing workflow; checks never contact the OFC.
- No token or key is committed; the test gateway's keys are generated at test time.

## Open Questions
- [ ] _none_

## Product Decisions
- Only the four definitions of a released version are published: they are what this project writes and owns, and what profiles and consumers resolve. The example profile is an example, not a profile to find in a public catalogue; the schema bundle and codelists wait until their reuse terms are confirmed, because publishing them is redistribution. This answers the briefing's question who publishes the INSPIRE artifacts to the OFC: not yet (2026-12-09).
- Publishing runs automatically at the end of every release when an OFC is configured, and by hand for any released version, so the definitions reach the OFC without a manual step and earlier releases can follow once the first OFC exists. Never in rehearsals or dry runs: a definition's own version is not the plug-in's, so a rehearsal would publish real definitions. The bytes come from the GitHub Release, checked against `SHA256SUMS` and the attestations (2026-12-09).
- `OFC_BASE_URL` is a repository variable and `OFC_PUBLISHER_TOKEN` a secret in an environment `ofc` limited to tags `v*`, without a required reviewer: the release's approval covers the automatic run, a manual run is deliberate, and the OFC never changes a stored version. The token is the OFF project's publisher identity, so every `open-fitness-framework.org/defs/…` id has one owner (2026-12-09).
- The collision rule is off-engine PROJ-18's: look first, send only what is missing, send nothing when an id holds other bytes; transient failures are retried for 10 minutes, permanent ones stop at once (2026-12-09).
- The tests run against the real OFC image (0.1.1) in the CI job with Docker, which also proves that the OFC's off-core accepts our definitions, and against a stand-in in every build for the retry and refusal cases (2026-12-09).
- The feature is built now although no OFC is deployed; the first real publication waits for a deployed OFC and its token, which are prerequisites for publishing, not for building (2026-12-09).
- The attestation check names the signer's repository, `thorsten-reitz/factory-pipelines`: without it, `gh` refuses the definitions of every release, which the stand-in for `gh` in the tests did not show (issue #76, 2026-12-28).
