# PROJ-12: Release to GitHub Releases and Maven Central — QA report

**Date:** 2026-12-09 · **Branch:** `factory/52` · **Basis:** [spec.md](spec.md), [design.md](design.md)

## How it was tested

- **Locally** (Java 21.0.13): every check of `.factory/setup.json` through `.github/scripts/run-checks` (format, build, workflows, reproducible, dockerfile, release-config, release-scripts) — all green.
- **The component's own commands, locally**, from factory-pipelines v0.4.0 on a copy of the repository set to 0.1.0 (as a dry run does): `set-version`, `check-version`, `stage` (the `-Prelease deploy` staging and the component's content check of the six Central files: completeness, POM metadata, SBOM against `dependency:list`, licence in every JAR, `Implementation-Version`), `bundle --throwaway` (signed with a throwaway key, signatures and checksums verified), `check-jars`, and our asset command.
- **The gate's rebuild:** a separate copy, `scripts/release/set-version 0.1.0`, `./mvnw package`, `scripts/release/check-plugin-jar` against the staged JAR: the same SHA-256 (`9f8663…4b61`), and `pom.xml` byte-equal to the component's change.
- **The release workflow's dry run on this pull request** ([run 48259441414](https://github.com/open-fitness-framework/off-checks-inspire-tn/actions/runs/48259441414), green): the component's build stage (mode and tag; checks on Java 21 and 25 with `check-ofe-pin`; reproducibility; staging and Central check; bundle signed with a throwaway key; release files with our asset command); the service-path gate with the unpacked artifacts archive (CLI path, service path, Compose example) and "plug-in JAR off-checks-inspire-tn-0.1.0.jar: SHA-256 c351787e…07dcc, the same as the staged JAR"; the notes job (README names checked, section written, artifact `release-0.1.0-notes-section`, two NOTICE warnings as annotations). Artifacts: `release-0.1.0-staging`, `-files`, `-dry-run-bundle`, `-notes-section`. The performance gate was skipped, as on every pull request.
- What cannot run before the merge: a real tag, the approval, the Central Portal upload, the attestations, the GitHub Release and the next-snapshot PR. They are the component's (tested there) and are proven by the rehearsal `v0.1.0-rc.1` after the merge (runbook).

## Acceptance criteria

| ID | Result | Evidence |
|---|---|---|
| AC-1 | ✅ (staged and checked; upload after merge) | `release.py stage 0.1.0`: JAR, `-sources.jar`, `-javadoc.jar`, `-cyclonedx.json`, `-cyclonedx.xml`, POM; "Central-Artefakte geprüft: 6 Dateien"; `bundle --throwaway`: each with `.asc`, `.md5`, `.sha1`, signatures valid. POM has name, description, URL, Apache-2.0, developers, SCM, issue management; after `set-version` no line mentions SNAPSHOT (`check-version`) |
| AC-2 | ✅ | `scripts/release/assets 0.1.0`: the JAR (the staged bytes; the script refuses others), `off-checks-inspire-tn-artifacts-0.1.0.tar.gz`, the four definitions under their names, `off-checks-inspire-tn-0.1.0-cyclonedx.json`; the component adds `SHA256SUMS` (`collect-assets`). Python tests `AssetsTest` |
| AC-3 | ✅ | Archive = `artifacts/` + `NOTICE` + `LICENSE` under `off-checks-inspire-tn-artifacts-<v>/`, reproducible (fixed mtime, uid 0, gzip mtime 0; test). `CliPathIT` (10 tests) green with the unpacked archive as `--artifact-dir` (`-Dofe.e2e.artifactDir`); with a wrong directory it fails (property really used). The service-path gate runs CLI and service path with the archive in every release run |
| AC-4 | ✅ | `release_tn.py notes-section` on the real files: OFE versions from the CHANGELOG row, four definitions with id, version and SHA-256, 13 pinned artifacts, performance per variant and layout with run link (or the reason), two sentences for the NOTICE groups 3 and 5. `replace-section` keeps exactly one section (test). Release mode reads the released files (`gh release download`) |
| AC-5 | ✅ (after merge: visible on the rehearsal) | The component attests every file of the build stage (`files/*`) and the Central JARs; the notes job attests `SHA256SUMS`, which the component writes later |
| AC-6 | ✅ | Manifest `${project.version}` (only filtered file), `InspireTnChecksInfo` from `src/main/java-templates`; built JAR at 0.1.0: manifest versions, class constant and `Implementation-Version` 0.1.0 (`check-jars`); `VersionFromPomTest`, `ManifestConsistency` in `PluginJarIT`, `CliPathIT` compares `ofe checks list` with the built manifest. Definition bytes unchanged |
| AC-7 | ✅ | `scripts/release/prepare 0.1.0 --date 2026-12-10` with the downloaded component v0.4.0 on a clone: CHANGELOG `[0.1.0] - 2026-12-10`, `pom.xml` 0.1.0 and timestamp, README `VERSION=0.1.0`, four definitions recorded with `recordedBy: 0.1.0`. `0.1` and `0.1.0-rc.1` fail with no change; nothing to release fails with no change (`PrepareTest`) |
| AC-8 | ✅ (component) | Tag forms and "on `main`" are checked by the component's first job; `release.yml` starts on every tag |
| AC-9 | ✅ (dry run on this PR; performance gate after merge or by "Run workflow") | Build stage with `checks: scripts/release/check-ofe-pin` (OFE 0.2.0 on Central, ≥ 0.2.0; tests for 0.1.0, SNAPSHOT, rc, missing); gates `service-path` and `performance` with SHA-256 comparison |
| AC-10 | ✅ (component) | `publish` calls `java-release-publish.yml@v0.4.0` (environment `release`) only for release and rehearsal |
| AC-11 | ✅ (component) | Preflight, bundle from the build-stage files, Central upload and wait: component |
| AC-12 | ✅ | `notes` needs `publish`; runs after the GitHub Release and the next-snapshot PR |
| AC-13 | ✅ | `src/build/released-definitions.json` starts empty; only `prepare` adds (`PrepareTest`: a later preparation adds only new id/version pairs) |
| AC-14 | ✅ | `ReleasedDefinitionsIT` in every `verify`; live: a recorded digest that differs fails with "…has changed: sha-256 87323b…, recorded 0000…01; a released definition never changes its bytes, a change needs a new definition version". Missing without a `### Removed` note fails (unit tests) |
| AC-15 | ✅ (after merge: "Run workflow") | `workflow_dispatch` with `dry-run`; the component signs with a throwaway key and touches no secret; gates incl. performance; artifacts `-staging`, `-files`, `-dry-run-bundle`, `-notes-section`; NOTICE warning in summary and annotations |
| AC-16 | ✅ | `pull_request.paths`: `release.yml`, `.factory/release.json`, `scripts/release/**`, `pom.xml`, `.mvn/**`, the plug-in manifest (not `CHANGELOG.md`); performance gate `if: github.event_name != 'pull_request'`; concurrency cancels only PR runs. This PR started the dry run |
| AC-17 | ✅ | Both stages `@v0.4.0`; the six secrets by name only to `publish`; other actions pinned to SHAs; job permissions as listed in the component README; `actionlint` green |
| AC-21 | ✅ (component; after merge: rehearsal) | Same path for `vX.Y.Z-rc.N`; the notes job also edits the pre-release |
| AC-22 | ✅ | `.factory/release.json` valid against the v0.4.0 schema; `release-config` uses the component's validator at the version `release.yml` calls and fails on an unknown key (`central.extra`: "unbekannter Schlüssel"); profile `release` without GPG or Central plugin |
| AC-18 | ✅ | README section 7: "Download a release" first (with `VERSION=`, allowlist entry from `SHA256SUMS`), verification (`sha256sum`, `gh attestation verify`, GPG with the key fingerprint), Maven coordinates, "Building it yourself" second; `check-readme` in the notes job compares the shown names with the release files (all modes) |
| AC-19 | ✅ | `docs/operations.md` section 6 (secrets as the component reads them), section 10 "Release" (component README link, publishes, own check and gates, notes section, prepare, rehearsal, "Re-run failed jobs", next-snapshot PR, tags never moved, bad release), section 11 (ruleset, App); `docs/stack.md` |
| AC-20 | ✅ | All checks green locally on Java 21; CI on Java 21 and 25 |

## Edge cases

- EC-1, EC-4, EC-7, EC-8, EC-9: component behaviour, described in the runbook; the notes job replaces its section on a re-run (test).
- EC-2: component (first job).
- EC-3: a failing gate stops `publish` (it `needs` both gates); its job summary has the details.
- EC-5: release continues; sentences in the section; warning in the dry run.
- EC-6: `ReleasedDefinitionsIT` fails in the PR.
- EC-10: `check-plugin-jar` / `scripts/performance --staged-jar` fail naming both digests (test).
- EC-11: a recorded definition stays recorded under the version that recorded it; the next preparation adds nothing for it (`PrepareTest`).

## Security

- No secret, key or token committed; the dry run signs with the component's throwaway key. gitleaks green on every commit.
- Secrets reach only the publish stage, by name. Gates and notes have no secrets; the notes job has `contents: write` (edit the release), `attestations: write`, `id-token: write`.
- Release scripts read only repository files, the release files and the performance results; they print no dataset content.

## Not verifiable before the merge

The rehearsal `v0.1.0-rc.1` proves the environment, the secrets, the key at the Central Portal, the attestations, the pre-release with the notes section and the next-snapshot change; then the release `v0.1.0`. Both are the maintainer's call.
