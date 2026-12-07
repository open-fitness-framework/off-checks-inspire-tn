# Design: PROJ-2 CI (Maven, Java 21 and 25)

**Spec:** [spec.md](spec.md)

## A) Components
```
.github/
+-- workflows/ci.yml          project-owned CI: job "Checks (Java 21)" and "Checks (Java 25)"
|   +-- check out (no persisted credentials)
|   +-- set up Temurin <matrix java>
|   +-- restore/save Maven repository + wrapper cache
|   +-- .github/scripts/run-checks       every check from .factory/setup.json, summary table
|   +-- upload JaCoCo report             artifact jacoco-report-java-<n>
+-- scripts/
|   +-- run-checks            runs all checks of .factory/setup.json, keeps going after a red one,
|   |                         names the failing gate, writes the job summary, exits non-zero on any red
|   +-- actionlint            pinned actionlint + shellcheck (downloaded, SHA-256 verified, cached);
|   |                         lints project-owned workflows and the scripts, excludes tf-*.yml
|   +-- check-reproducible    builds the committed sources twice in separate folders, compares the JAR digests
+-- dependabot.yml            weekly Maven and GitHub Actions update PRs
.factory/setup.json           checks: format, build, workflows (+ reproducible)
```

## B) Data Model
No data. The only "data" is the job summary per Java version:

| Check | Command | Result | Failing gate |
|---|---|---|---|

followed by a collapsed block per failing check with the relevant error lines (no full log).

Stored in: the GitHub Actions run (job summary, artifact `jacoco-report-java-21` / `-25`, 14 days).

## C) Technical Decisions
- **One list of checks:** CI reads `.factory/setup.json` instead of duplicating commands, so green in `factory-verify` and green in CI mean the same (AC-2, AC-8).
- **`build` runs `./mvnw -B verify`** which already contains Spotless, Error Prone + NullAway, `-Xlint:all -Werror`, forbidden-apis, tests, JaCoCo (90 % / 85 %), javadoc and enforcer. `run-checks` reads the Maven log and names the plug-in that failed (formatting, NullAway, Error Prone, javac lint, forbidden APIs, tests, coverage, javadoc, enforcer) (AC-3).
- **`reproducible` as an extra check:** proves AC-7 on every run, not only once. It builds `package` twice from `git archive HEAD` in two temporary folders and compares SHA-256 of the plug-in JAR. Today that is the skeleton JAR; PROJ-3 adds shading and keeps this check green.
- **actionlint pinned in a script** (1.7.12, shellcheck 0.11.0, verified by SHA-256) instead of whatever is installed: the same version runs locally, in the factory and in CI. The organisation-managed `tf-*.yml` are excluded because this repo must not change them (EC-5); every project-owned workflow is linted.
- **Actions pinned by commit SHA** with the version as comment: `actions/checkout` v7.0.1, `actions/setup-java` v6.3.0, `actions/cache` v6.1.0, `actions/upload-artifact` v7.0.2 (same as off-core). `permissions: contents: read` only (AC-6).
- **Maven cache through `actions/cache` with `restore-keys`** instead of `setup-java`'s `cache: maven`: after a POM change the previous cache is still restored, so Maven Central rate limits stay rare (EC-4); retries are already in `.mvn/maven.config`.
- **Concurrency per PR/branch**, cancel in progress only for PRs; runs on `main` always finish.
- **`fail-fast: false`** so a red Java 25 does not hide the Java 21 result (EC-1).
- **No publishing:** no `secrets`, no write permissions, no deploy or release step (AC-9, AC-10).
- **Dependabot:** Maven (minor/patch grouped in one PR because all versions are neighbouring properties in `pom.xml`; majors separate) and GitHub Actions (grouped; `tf-*.yml` excluded). Never auto-merged (EC-3).

## D) Dependencies
- No new Maven dependencies. Build-time tools for the workflow lint only (actionlint, shellcheck), pinned by version and digest.

## E) Backend Needed?
No.

## F) Operations
- **New dependencies → health check:** none
- **New state → `state`:** none
- **New secrets (names only):** none
- **Feature flag:** none

## Decision Log
- **Decision:** project-owned `ci.yml` | **Alternative:** factory-pipelines `delivery.yml` | **Trade-off:** own maintenance, but no container image or test environment for a JAR (docs/operations.md section 9) (2026-12-07)
- **Decision:** no documentation-only shortcut | **Alternative:** skip the build for docs-only changes like off-core | **Trade-off:** slower docs PRs, but AC-1 holds literally: every PR runs `verify` (2026-12-07)
- **Decision:** reproducibility as a permanent check | **Alternative:** prove it once in the QA report | **Trade-off:** about one minute more per job, but a regression (e.g. in shading) is caught at once (2026-12-07)
