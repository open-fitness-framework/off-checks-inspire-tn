# PROJ-2: CI (Maven, Java 21 and 25)

**Status:** Planned
**Type:** Platform
**Created:** 2026-12-07

## Dependencies
- PROJ-1 (Conventions check)

## Prerequisites (human)
- [ ] GitHub Actions is allowed in the repo (Settings → Actions → General)
- [ ] Dependabot alerts and security updates are on (Settings → Code security)

## User Stories
- As the project owner I want every pull request to run all quality gates on Java 21 and 25 automatically so that I only merge tested changes.
- As the factory I want CI to run the same checks as `factory-verify` so that green locally and green in CI mean the same.
- As a maintainer I want dependency updates as pull requests so that vulnerable libraries (for example JTS) are replaced quickly.

## Out of Scope
- Publishing to GitHub Releases or Maven Central, signing, the `release` environment (PROJ-12)
- The manual performance workflow (PROJ-10) and the end-to-end tests with the `ofe` JAR (PROJ-9); this spec only makes sure that `verify` runs them once they exist
- Docker image, test environment, health endpoints, deploys: the plug-in is not deployed as a service (see `docs/operations.md`)
- The checks themselves (PROJ-3 onwards)

## Acceptance Criteria
- [ ] AC-1: Given a pull request is opened or updated, or a push to `main` happens, when GitHub starts the workflows, then `.github/workflows/ci.yml` runs `./mvnw -B verify` on Java 21 and on Java 25 (Temurin), and the run on this spec's PR is green on both.
- [ ] AC-2: Given the workflow runs, then it also runs every check from `.factory/setup.json` that is not part of `verify`, and shows every check with its result in the job summary, not just the first red one.
- [ ] AC-3: Given a change that breaks formatting, introduces an Error Prone or NullAway finding, uses a forbidden network or process API in main code, or drops coverage below 90 % lines or 85 % branches, when CI runs, then it fails and the summary names the failing gate.
- [ ] AC-4: Given the JaCoCo report is produced, when the run finishes, then the report is attached as a workflow artifact.
- [ ] AC-5: Given `.github/dependabot.yml`, then Dependabot opens weekly update PRs for Maven and GitHub Actions.
- [ ] AC-6: Given the workflow file, then every third-party action is pinned to a full commit SHA (with the version as a comment), and the workflow has `permissions: contents: read` and nothing more.
- [ ] AC-7: Given the same commit is built twice, when the two plug-in JARs are compared, then they are byte-identical (`project.build.outputTimestamp` set in `pom.xml`).
- [ ] AC-8: Given `factory-verify` runs, then `.factory/setup.json` contains the checks `format`, `build` and `workflows` (`actionlint`) and all of them are green.
- [ ] AC-9: Given the repo, then neither the workflow nor any test fixture contain secrets other than clearly marked generated test keys.
- [ ] AC-10: Given a push to `main`, when the workflow runs, then it builds and tests and publishes nothing. _(after merge)_

## Edge Cases
- EC-1: A check fails only on Java 25 (e.g. a deprecation turned into an error by `-Werror`) → fix it so that both versions are green; never drop Java 25 from the matrix to get green.
- EC-2: Error Prone is not yet compatible with a new JDK release → pin the compatible Error Prone version and note it in `docs/stack.md`; do not switch the plugin off.
- EC-3: A Dependabot PR breaks the build → CI is red on that PR, and it is not merged automatically.
- EC-4: Maven Central rate-limits the runner (`HTTP Status: 429`) → Maven retries (`.mvn/maven.config`); CI restores the Maven cache so that it stays rare.
- EC-5: actionlint reports a finding in one of the organisation-managed workflows (`tf-*.yml`), which this repo must not change → the check excludes exactly those files with a comment naming why; findings in project-owned workflows always fail.

## Technical Requirements (optional)
- `actions/setup-java` with `distribution: temurin` and Maven cache; a matrix over `java: [21, 25]`.
- Concurrency group per branch with `cancel-in-progress: true` for PRs.
- The workflow is project-owned. The `factory-pipelines` caller workflow is intentionally not used (deviation in `docs/operations.md`).
- Job names stay stable (`Checks (Java 21)`, `Checks (Java 25)`), because the organisation rulesets require them by name.

## Open Questions
- [ ] _none_

## Product Decisions
- Adapted from the platform template to a plug-in JAR, as off-core's PROJ-2: Maven matrix instead of image build and test environment (2026-12-07).
- Dependabot instead of Renovate: no GitHub App needed (2026-12-07).
