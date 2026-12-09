# PROJ-12: Release to GitHub Releases and Maven Central

**Status:** Planned
**Created:** 2026-12-08

## Dependencies
- PROJ-9 (example profile and end-to-end tests): the OFE pin on a release with off-engine PROJ-19, the CLI end-to-end tests, the derived image and the CI job with Docker, `CHANGELOG.md`
- PROJ-10 (performance at the design target): `performance.yml`, called as a reusable workflow before anything is published
- PROJ-11 (template guide): the README this feature extends, its tests and the Compose example
- PROJ-14 (lean resolution index): without it the design target does not fit 2 GiB and the performance gate fails
- PROJ-15 (performance in the check runner's worker layout): the performance run measures the runner layout as well, so the gate and the release notes cover both layouts
- Follows off-engine's release flow (off-engine PROJ-16, itself taken from off-core), without the image

## Prerequisites (human)
- [x] GitHub environment `release` with you as required reviewer, restricted to tags `v*`, holding the secrets of `docs/operations.md` section 6 (`MAVEN_CENTRAL_USERNAME`, `MAVEN_CENTRAL_TOKEN`, `GPG_PRIVATE_KEY` with the OFF release signing subkey only, `GPG_PASSPHRASE`)
- [x] Settings → Actions → General → "Allow GitHub Actions to create and approve pull requests" (the release opens the next `-SNAPSHOT` pull request)

## User Stories
- As an operator, I want a released plug-in JAR and an artifacts archive that I can download, verify and mount, so that I can install the plug-in without building it.
- As a profile author, I want each release to list its definitions and pinned artifacts with their digests, and the definitions as separate files, so that I can pin them in a profile.
- As a plug-in author or tool builder, I want the plug-in on Maven Central with sources, javadoc and signatures, so that I can depend on it like any library.
- As the maintainer, I want a release to be one tag plus one approval, with every check automatic, the design target proven and nothing published without my approval, so that releases are safe and repeatable.
- As a consumer of reports, I want a definition that has been released never to change its bytes, so that a report stays readable as it was issued.

## Out of Scope
- A published container image (PRD non-goal); the derived image stays an example
- Publishing to the OFC (PROJ-13)
- Snapshot publishing, automatic releases on merge, cosign or Sigstore signatures beyond GPG and GitHub attestations
- Downloading the ISO 19139 schemas or the codelists at installation time instead of vendoring them (a separate spec, only if a rights holder refuses)
- Creating the Central account, the namespace, the signing key, the environment and its secrets (human)

## Acceptance Criteria

**Published files**
- [ ] AC-1: Given a release `X.Y.Z`, then Maven Central receives `org.open-fitness-framework:off-checks-inspire-tn:X.Y.Z` with the JAR, `-sources.jar`, `-javadoc.jar`, a CycloneDX SBOM (JSON and XML, classifier `cyclonedx`) and the POM, each with a GPG signature (`.asc`) and `.md5`/`.sha1` checksums; the POM has name, description, URL, license (Apache-2.0), developers, SCM and issue management, and no `-SNAPSHOT` version or dependency.
- [ ] AC-2: Given the GitHub Release of tag `vX.Y.Z`, then it has these files and no others: `off-checks-inspire-tn-X.Y.Z.jar` (the same bytes as on Maven Central); `off-checks-inspire-tn-artifacts-X.Y.Z.tar.gz`; the four definition documents under their file names in `src/main/resources/definitions/`; the SBOM of AC-1 (JSON); and `SHA256SUMS` covering every other attached file.
- [ ] AC-3: Given the artifacts archive, when it is unpacked, then it is an artifact directory that an OFE can use as it is: the schema bundle, the codelist snapshots, `artifacts.json`, the example profile and the file lists, exactly the bytes of `artifacts/` at the tag, plus `NOTICE` and `LICENSE`; PROJ-9's CLI path passes with it as `--artifact-dir` and the released JAR in the plug-in directory.
- [ ] AC-4: Given the release notes, then they contain: the `CHANGELOG.md` section of the version; the supported OFE versions; the four definitions with id, version and digest; the pinned artifacts with id and digest; the figures of the release's own performance run (for each layout, in-process and runner: each check's wall time and the peak memory; and a link to the run); and, for each group that `NOTICE` marks as "NOT YET CONFIRMED", a sentence that its reuse terms are still being clarified.
- [ ] AC-5: Given every file of AC-2, then a GitHub build provenance attestation exists for it, so that `gh attestation verify <file> --repo open-fitness-framework/off-checks-inspire-tn` succeeds.
- [ ] AC-6: Given the released JAR, then every check's `version` in the plug-in manifest and in the check classes, and the JAR manifest's `Implementation-Version`, equal `X.Y.Z`; `ofe checks list` with the pinned OFE shows that version.

**Release flow**
- [ ] AC-7: Given the release preparation, then a script sets the version in `pom.xml`, in the plug-in manifest and in the README's `VERSION=` lines, and checks that `CHANGELOG.md` has a section for it; the change reaches `main` through a normal pull request. The first release is `0.1.0`.
- [ ] AC-8: Given a tag `vX.Y.Z` on a commit of `main`, then the release workflow starts; another tag form or a commit not on `main` fails before anything is built.
- [ ] AC-9: Given a release run, then before anything is signed or uploaded it checks, and stops with a message naming the failed gate otherwise: the tag equals the POM version without `-SNAPSHOT`; `CHANGELOG.md` has the section; the OFE pin is a released version that contains off-engine PROJ-19 (0.2.0 or later); `./mvnw -B verify` passes on Java 21 and 25 (with PROJ-9's CLI end-to-end tests, PROJ-11's README tests and the released-definitions test of AC-14); the reproducible-build check passes; the service path with Docker passes (PROJ-9's derived image and PROJ-11's Compose example); and PROJ-10's full performance run on the tagged commit passes, with both layouts (PROJ-15) (a run marked "over budget" without a failure does not stop the release).
- [ ] AC-10: Given the gates pass, then the job that signs and publishes runs in the environment `release` and waits for approval; without approval nothing is signed with the release key, uploaded or attached.
- [ ] AC-11: Given approval, then exactly the JAR the gates tested is signed and published (no rebuild); the Maven artifacts go to the Central Portal as one bundle with publishing type "automatic", and the workflow waits for the portal's result and fails with its messages if validation fails.
- [ ] AC-12: Given a successful publication, then the GitHub Release of AC-2 to AC-5 is created for the tag, and a pull request sets the next patch `-SNAPSHOT` version, adds an empty "Unreleased" section to `CHANGELOG.md` and adds the released definitions to the record of AC-13.

**Released definitions**
- [ ] AC-13: Given the repository, then a record lists every released definition with id, version, digest and the plug-in version that first shipped it; it starts empty and grows only through the pull request of AC-12.
- [ ] AC-14: Given `./mvnw -B verify`, when a definition in the JAR has the id and version of a recorded definition but different bytes, then the build fails, naming the definition and saying that a change needs a new definition version. A recorded definition missing from the JAR fails the build unless `CHANGELOG.md` notes its removal.

**Dry run**
- [ ] AC-15: Given the workflow started by hand with `dry-run: true` and a version, then it runs every gate of AC-9 and builds every file of AC-1 to AC-6, signs with a key generated for the run, accesses no secret of `release`, uploads and attaches nothing, checks the bundle against the Central rules, and keeps the bundle, the release files and the draft release notes as workflow artifacts; a group marked "NOT YET CONFIRMED" in `NOTICE` gives a warning in the summary.
- [ ] AC-16: Given a pull request that changes the release workflow, its scripts, POM packaging or the plug-in manifest, then CI runs the dry run without the performance gate; the dry run started by hand includes it.
- [ ] AC-17: Given the release workflow, then every third-party action is pinned to a full commit SHA with the version as a comment, `actionlint` passes, permissions are the least each job needs, and the secrets are referenced only in the job bound to `release`.

**Documents**
- [ ] AC-18: Given `README.md`, then its installation section shows downloading the JAR and the artifacts archive from GitHub Releases as the first way (building it yourself second), with a `VERSION=` line set by AC-7 and the plug-in allowlist entry taken from `SHA256SUMS`; it shows how to verify a download (`sha256sum -c SHA256SUMS`, `gh attestation verify`, the GPG signature on Maven Central with the OFF release key's fingerprint) and the Maven coordinates. In the dry run, a test checks that the file names the README shows are those the release produces.
- [ ] AC-19: Given `docs/operations.md`, then its release runbook describes AC-7 to AC-16, how to re-run the GitHub Release step for a tag whose Central upload succeeded, and the bad-release procedure; given `docs/stack.md`, then it describes the release as built.
- [ ] AC-20: Given `./mvnw -B verify` on Java 21 and 25, then every check in `.factory/setup.json` is green, and the coverage gates and forbidden-apis still hold for the main code.

## Edge Cases
- EC-1: The Central upload succeeds but creating the GitHub Release fails → the workflow fails; the runbook says how to re-run only the GitHub Release step for the same tag (the Central version cannot be published again).
- EC-2: A tag for a version already on Maven Central → the run fails at AC-9 before anything is built; the workflow never moves or deletes a tag.
- EC-3: The performance run fails (timeout, memory kill or wrong results) → nothing is published; the summary links the performance run's summary.
- EC-4: The approval is not given within the environment's waiting time → nothing is published; a new run for the same tag starts again at the gates.
- EC-5: `NOTICE` marks a group as "NOT YET CONFIRMED" → the release continues; AC-4's sentence is in the notes and the dry run warns.
- EC-6: A definition is deliberately changed after a release without a new version → AC-14 fails the build in the pull request, before any release.

## Technical Requirements (optional)
- Reuse off-engine's and off-core's release scripts and workflow structure where possible (version setting, bundle build and check, upload, throwaway signing key for dry runs).
- No secret, private key or token is committed; the dry run's signing key is generated per run.
- The performance gate calls `.github/workflows/performance.yml` (`workflow_call`, PROJ-10) on the tagged commit.

## Open Questions
- [ ] _none_

## Product Decisions
- The release flow is off-engine's without the image: a version PR, a `vX.Y.Z` tag on `main`, automatic gates, one approval in `release`, a signed Central bundle, a GitHub Release, attestations, the next `-SNAPSHOT` PR and a dry run. The first release is 0.1.0 (2026-12-08).
- PROJ-10's full performance run is a release gate, although it adds about 1.5 hours: it is the only proof of the PRD's design target. Only a failure stops the release, not an "over budget" mark (2026-12-08).
- The GitHub Release carries what operators and profile authors need without building anything: the JAR, an artifacts archive that is a ready artifact directory, the four definitions as separate files, the SBOM, `SHA256SUMS` and attestations. The release notes are the one place that lists the digests; the README points to them (2026-12-08).
- A released definition never changes its bytes: a record of released definitions grows with each release, and a test fails the build on any change; removing one is allowed with a CHANGELOG note, because the OFC and earlier releases keep it. Before the first release, definitions may still change under the same version (PROJ-14) (2026-12-08).
- The unconfirmed reuse terms of the ISO 19139 schemas and the INSPIRE codelists do not block a release; every release that ships them says so in its notes, and `NOTICE` keeps saying so until the terms are confirmed. The decision to release stays with the maintainer. The PRD's success criterion, the build order and `docs/operations.md` are adjusted accordingly (2026-12-08).
- The README gains the download as the first way to install, verification of downloads and the Maven coordinates, which PROJ-11 left to this feature (2026-12-08).
- PROJ-15 is built before this feature, so the performance gate proves the runner layout as well and the release notes show the figures of both layouts (2026-12-08).
