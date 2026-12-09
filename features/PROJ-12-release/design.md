# PROJ-12: Release to GitHub Releases and Maven Central — Design

**Spec:** [spec.md](spec.md) · **Built on:** factory-pipelines `java-release` v0.4.0 (two stages, "Eigene Gates")

## In one paragraph

A release is a tag `vX.Y.Z` on `main` plus one approval. `.github/workflows/release.yml` calls the component's build stage, then runs this repository's two gates (service path with Docker, full performance run in both layouts) on a plug-in JAR that is proven byte-equal to the staged one, then calls the component's publish stage (waits for approval in `release`, signs, uploads to Central, attests, creates the GitHub Release, opens the next-snapshot PR), and finally runs this repository's notes job, which appends one section to the release notes and attests `SHA256SUMS`. A rehearsal tag `vX.Y.Z-rc.N` takes the same path without publishing a version; pull requests and "Run workflow" are dry runs. Everything the component does is configured in `.factory/release.json`; this repository only adds what is specific to it.

## Flow

```
tag vX.Y.Z / vX.Y.Z-rc.N        PR (release files)           Run workflow (dry-run)
          │                              │                              │
  build      java-release-build.yml@v0.4.0 (no secrets)
             mode and tag · checks on Java 21 and 25 (./mvnw -B verify, incl. AC-14 test)
             own check: scripts/release/check-ofe-pin · reproducible · staged Central files
             · bundle signed with a throwaway key · release files (our asset command)
          │
  service-path   gate: ServicePathIT + ComposeExampleIT (Docker), JAR SHA-256 = staged
  performance    gate: performance.yml (full size, both layouts), JAR SHA-256 = staged
                 (not on pull requests)
          │
  publish    java-release-publish.yml@v0.4.0 (environment "release": approval)
             preflight · sign + upload to Central (rehearsal: validate and drop)
             · attestations of the build-stage files · GitHub Release · next-snapshot PR
          │
  notes      our job: appends the "Plug-in details" section (replaces it on a re-run),
             attests SHA256SUMS; in a dry run: writes the section as artifact and summary,
             and checks the README's file names against the release files
```

## Components

| Part | What it is | Spec |
|---|---|---|
| `.github/workflows/release.yml` | the caller: triggers (every tag, `workflow_dispatch` with `dry-run`/`version`, PRs on the release files), concurrency, the jobs above. Secrets by name to `publish` only; least permissions per job | AC-8 to AC-12, AC-15 to AC-17, AC-21 |
| `.github/workflows/performance.yml` | gains `workflow_call` inputs `version` and `staging-artifact`. With them it sets the run's version (like the component), and `scripts/performance` checks the built JAR against the staged SHA-256 before measuring. Manual runs stay as they are | AC-9, EC-10 |
| `.factory/release.json` | name, Java 21/25, own check, Central (namespace, one module at `.`, stage command without ITs and JaCoCo), the asset command, the snapshot message | AC-22 |
| `.github/scripts/release-config` | the `release-config` check: downloads factory-pipelines at the ref that `release.yml` calls (cached) and validates `.factory/release.json` with the component's own validator (schema of that version, unknown keys fail) | AC-22 |
| `scripts/release/prepare` | template `java-release-prepare.sh`; first checks our two steps can run, then the component's `prepare-version`, then sets the README's `VERSION=` lines and records the definitions | AC-7, AC-13 |
| `scripts/release/check-ofe-pin` | own check in the build stage: `off-engine.version` is `X.Y.Z` ≥ 0.2.0 and its POM exists on Maven Central | AC-9 |
| `scripts/release/assets` | the asset command: copies the plug-in JAR, packs the artifacts archive (`artifacts/` + `NOTICE` + `LICENSE`, deterministic tar.gz), the four definitions and the SBOM (JSON) into `$ASSETS` | AC-2, AC-3 |
| `scripts/release/set-version`, `check-plugin-jar` | gates: the same POM version change the component makes (one `<version>` replaced, so the rebuild is byte-equal) and the SHA-256 comparison naming both digests | AC-9, EC-10 |
| `scripts/release/release_notes.py` | builds the notes section from the released files (definitions, `artifacts.json` in the archive, `NOTICE`), the performance `results.json` and the CHANGELOG's supported OFE versions; replaces its own section between markers; checks README file names | AC-4, AC-18, EC-5 |
| `scripts/release/definitions_record.py` | adds unrecorded definitions to the record (used by `prepare`) | AC-13 |
| `src/build/released-definitions.json` | the record: `{"definitions": []}` until the first preparation; entries `id`, `version`, `digest`, `recordedBy` | AC-13 |
| `ReleasedDefinitionsIT` (+ unit test of the rule) | AC-14 against the packaged JAR: same id and version with other bytes fails; a recorded definition missing from the JAR fails unless `CHANGELOG.md` names its id in a `### Removed` subsection | AC-14, EC-6, EC-11 |
| `scripts/release/tests/` | Python `unittest` for the scripts, run by a new check `release-scripts` | AC-20 |

## Versions come from `pom.xml` (AC-6)

- `src/main/resources/META-INF/ofe/plugin-manifest.json` has `"version": "${project.version}"`. Only this file is filtered (own `<resource>` entry, `${*}` delimiters only); definitions and other resources are never filtered, so their bytes stay exact.
- `InspireTnChecksInfo` moves to `src/main/java-templates/` and is generated by `templating-maven-plugin` with `VERSION = "${project.version}"`; the four checks keep returning it.
- `Implementation-Version` comes from `addDefaultImplementationEntries` as before.
- Tests: the manifest consistency test (JAR versions = POM version, as before), a test that no source file states a version by hand, and `CliPathIT` compares `ofe checks list` with the built manifest.

So the component's version changes (prepare, rehearsal/dry-run `set-version`, next snapshot), which touch only `pom.xml` and `CHANGELOG.md`, keep every version right.

## Gates test the staged JAR (AC-9, EC-10)

The build is reproducible, so each gate checks out the tagged commit, applies the same version change as the build stage (rehearsals and dry runs), builds, and compares the SHA-256 of `target/off-checks-inspire-tn-<version>.jar` with the JAR in the build stage's artifact `release-<version>-staging`. A difference fails the gate and names both digests. The service-path gate compares after its tests (the tested JAR), the performance gate before measuring (no 30-minute run on a wrong JAR).

## Notes section (AC-4)

Appended after the component's text, between `<!-- off-checks-inspire-tn:details:start -->` and `…:end -->`; a re-run replaces exactly that block. Content, in this order: supported OFE versions (from `CHANGELOG.md`'s "Supported OFE versions" table row of the version, falling back to the minimum stated there); the four definitions with id, version and SHA-256 of the released files; the pinned artifacts with id and digest from `artifacts.json` inside the released archive; the performance figures per variant and layout (each check's wall time, peak memory) from this run's `performance-results` artifact, with a link to the run (PR dry runs say there was no performance gate); one sentence per `NOTICE` group marked "NOT YET CONFIRMED". In a dry run the section goes to the summary and the artifact `release-<version>-notes-section`; groups not confirmed give a `::warning::`.

`SHA256SUMS` is created by the component after its attestation step, so the notes job attests it (`actions/attest-build-provenance`, same pinned SHA as the component) — every file of AC-2 then has a provenance attestation (AC-5).

## POM

- Pinned `maven-install-plugin`, `maven-deploy-plugin`, `maven-source-plugin`, `cyclonedx-maven-plugin`, `templating-maven-plugin`.
- Profile `release`: sources JAR, javadoc JAR (with `META-INF/LICENSE` copied in), CycloneDX JSON+XML named `${artifactId}-${version}-cyclonedx`, runtime scopes only (the plug-in has no runtime dependency, so the SBOM lists none, matching `dependency:list`). No `maven-gpg-plugin`, no `central-publishing-maven-plugin`.
- The word "SNAPSHOT" appears only in `<version>` (the component refuses any POM line with it in a release).

## Security and permissions

- Secrets only in `publish`, passed by name (never `inherit`), as off-core does. Gates and notes have no secrets.
- `build`: `contents: read, id-token: write, actions: read, packages: read`; `publish`: `contents: write, packages: write, attestations: write, id-token: write, pull-requests: write`; gates: `contents: read`; `notes`: `contents: write` (edit the release), `attestations: write`, `id-token: write`.
- All third-party actions pinned to the SHAs already used in this repository (and by the component for `attest-build-provenance`).
- No key or token committed; the dry run signs with the component's throwaway key.

## Documents

README section 7 gets "Download a release" first (with `VERSION=` set by `prepare`, allowlist entry from `SHA256SUMS`), verification (`sha256sum -c`, `gh attestation verify`, GPG on Central with the key fingerprint), the Maven coordinates; building yourself second. `docs/operations.md`: release runbook (pointing to the component's README for the general flow), section 6 secrets, one-time steps. `docs/stack.md`: the release as built. `CHANGELOG.md`: an Unreleased entry.

## Assumptions

- The OFF release key for the README: primary key `73FF 89DD 9C8A 54E2 897E  9DC3 71DC B092 6F01 622E` ("Open Fitness Framework release signing"), signing subkey `FA96 7C1E 7E00 CA31 31B9  4679 5B92 A2F0 976C B5E6`. Taken from the signatures of off-core 0.1.0 and off-engine 0.2.0 on Maven Central and the key on keys.openpgp.org and keyserver.ubuntu.com (2026-12-09); the release environment's `GPG_PRIVATE_KEY` is that subkey (spec prerequisites).
- "Notes its removal" (AC-14) means: `CHANGELOG.md` has a `### Removed` subsection that names the definition's id.
- The `release-config` check needs network once per factory-pipelines version (download, then cached), like `actionlint`.
