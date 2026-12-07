# QA Report: PROJ-2 CI (Maven, Java 21 and 25) (#4)

**Spec:** [spec.md](spec.md) · **Design:** [design.md](design.md)
**Tested on:** 2026-12-07 · **Commit:** `31bc6f7` (plus this report)

## Result
**Production-ready:** Yes
- Acceptance criteria: 9 of 9 testable before the merge passed; AC-10 is checked after the merge
- Bugs: Critical 0 · High 0 · Medium 0 · Low 0

## Acceptance Criteria
- ✅ AC-1: `.github/workflows/ci.yml` triggers on `pull_request` and on `push` to `main`, matrix `java: ["21", "25"]` with `actions/setup-java` `distribution: temurin`. On PR #5 both jobs `Checks (Java 21)` and `Checks (Java 25)` were green (run 47868824190). Locally green on OpenJDK 21.0.13 and Temurin 25.0.5.
- ✅ AC-2: `.github/scripts/run-checks` runs every check of `.factory/setup.json` (`format`, `build`, `workflows`, `reproducible`), keeps going after a red check and writes a table of all checks with their result to the job summary. Fault test "formatting": both `format` and `build` appear as ❌ in the same table, not only the first one.
- ✅ AC-3: fault injection in a scratch worktree, one change per run, each run red with the gate named in the summary:
  | Fault | Failing gate in the summary |
  |---|---|
  | Badly formatted method | Formatting (Spotless / google-java-format) |
  | `new RuntimeException();` as a statement | Error Prone |
  | `return null` from a non-`@Nullable` method | NullAway |
  | `java.net.URI.create(...)` in main code | Forbidden APIs (no network, no processes in main code) |
  | Uncovered method (coverage below the limit) | Coverage (JaCoCo: needs >= 90 % lines, >= 85 % branches) |
- ✅ AC-4: the step "Upload JaCoCo report" (`if: !cancelled()`, so also after a red build) attached `jacoco-report-java-21` and `jacoco-report-java-25` to run 47868824190.
- ✅ AC-5: `.github/dependabot.yml` has `maven` and `github-actions`, both `interval: weekly`; no auto-merge anywhere.
- ✅ AC-6: four actions, each pinned to a full 40-character commit SHA with the version as comment; the SHAs were checked against the release tags through the GitHub API (checkout v7.0.1, setup-java v6.3.0, cache v6.1.0, upload-artifact v7.0.2). Top-level `permissions: contents: read`, no job-level permissions; checkout with `persist-credentials: false`.
- ✅ AC-7: `project.build.outputTimestamp` is set in `pom.xml`. The `reproducible` check builds the committed sources twice in separate folders (with a pause in between) and compares SHA-256: identical locally and in both CI jobs.
- ✅ AC-8: `.factory/setup.json` contains `format`, `build`, `workflows` (plus `reproducible`); all green in `factory-verify`.
- ✅ AC-9: the workflow uses no `secrets.*`; no key-, token- or password-like material in the workflow, the scripts or `src/`; the gitleaks scan of the PR is green.
- ⏳ AC-10 _(after merge)_: the workflow has no publish, release or deploy step and only read permissions, so a push to `main` can only build and test. Visible in the first CI run on `main` after the merge.

## Edge Cases
- ✅ EC-1: `fail-fast: false`, so a red Java 25 never hides Java 21; both versions are green today, nothing removed from the matrix.
- ✅ EC-2: Error Prone 2.53.0 works on Java 25 (green locally and in CI); no pin or note needed.
- ✅ EC-3: Dependabot PRs run the same `ci.yml`; nothing merges them automatically.
- ✅ EC-4: retries in `.mvn/maven.config` (unchanged); the Maven repository and wrapper are cached with `restore-keys`, so a changed `pom.xml` still restores the previous cache.
- ✅ EC-5: `.github/scripts/actionlint` lints every workflow except `tf-*.yml` (comment names why). Test: a broken `tf-bad.yml` → green; the same content as `own-bad.yml` → red with the finding.

## Security
- No findings. Least privilege (`contents: read`), no persisted Git credentials, no secrets, actions pinned by SHA, actionlint and shellcheck downloaded with a pinned version and verified by SHA-256 before use.

## Automated Tests
- Unit: the existing skeleton test runs in `verify` on both Java versions. The CI itself is tested by the fault-injection runs above and by the CI run on PR #5.

## Notes
- The reproducibility check compares two builds of the same commit with the same JDK. JARs built with different JDKs differ in the `Build-Jdk-Spec` manifest entry, which is expected.
- The plug-in JAR is still the skeleton JAR; shading follows in PROJ-3, and the `reproducible` check will cover it from then on.
