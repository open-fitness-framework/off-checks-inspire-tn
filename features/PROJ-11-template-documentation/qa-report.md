# QA Report: PROJ-11 Template Guide and Installation Examples (#44)

**Spec:** [spec.md](spec.md) · **Design:** [design.md](design.md)
**Tested on:** 2026-12-08 · **Commit:** the feature commits on `factory/44` (all checks of `.factory/setup.json` green on Java 21 locally; CI runs Java 21, 25 and the Docker job)

## Result
**Production-ready:** Yes, provided the CI job `Service path (Docker)` is green on the PR (the factory job has no Docker daemon, so AC-14 and AC-15 run only there)
- Acceptance criteria: 18 of 20 verified locally; AC-14 and AC-15 verified by the CI job (see the PR)
- Bugs: Critical 0 · High 0 · Medium 0 · Low 0

## Acceptance Criteria
- ✅ AC-1: eleven level-2 sections in the given order, status line gone (`ReadmeTest.hasTheElevenSectionsInOrderAndNoStatusLine`).
- ✅ AC-2: section 1 names the four checks, "evidence, never fitness", and the three things the reports do not say.
- ✅ AC-3: section 2 has the definitions table (id, version, kind, sentence, parameters), digests only by reference to the manifest and `ofe checks list --json` (no 64-hex value: `theProfileSectionContainsNoDigest`), the pinned artifacts and `ArtifactRef`, the example profile with the breaking fixture per requirement.
- ✅ AC-4: section 3 shows top-level directories and the packages, `tn.gml` and `tn.evidence` marked generic.
- ✅ AC-5: section 4: `./mvnw -B verify` and its gates, shaded JAR, `.shaded` relocation, `provided` scope, reproducibility.
- ✅ AC-6: section 5: manifest v1, service file, consistency test, definition pins, why bytes never change.
- ✅ AC-7: section 6: table of the six kinds of tests with how to run each.
- ✅ AC-8: section 7: local JAR, CLI path (key, `checks list` with the JAR's SHA-256, `--verify`, `assess` of `valid`), `deploy/compose.yml` with allowlist entry from `ofe checks list` and why the bytes must be identical, derived image, minimum OFE version 0.2.0 (equal to `CHANGELOG.md` and `off-engine.version`: `theOfeVersionIsThePinnedOne`).
- ✅ AC-9: section 8: CLI/`checks.runner=local` with `checks.plugins_in_process`, the runner, releases without PROJ-19, the allowlist, trust decision.
- ✅ AC-10: section 9: design target, figures with date `2026-12-08` and commit `550ec74` exactly as in `docs/operations.md` section 13 (row-by-row check in `theMeasuredFiguresAreThoseOfTheOperationsDocument`), sizing calculated not measured, worst case and second worker named.
- ✅ AC-11: section 10: five steps; every path, package and class named exists (`everyNameTheWalkThroughGivesExists`).
- ✅ AC-12: section 11 lists the five `NOTICE` groups with their titles and links `NOTICE`.
- ✅ AC-13: `deploy/compose.yml`: OFE image 0.2.0, runner settings, 512 MiB / 1 GiB / 2 GiB with off-engine's rule computed in `ComposeExampleTest`, read-only mounts in both services, signing key as Compose secret from a file, allowlist in both, `example.org` placeholders each with a comment; `deploy/compose.e2e.yml` comment corrected. `docker compose config` resolves it (and stops with a message when an input is missing).
- ⏳ AC-14: `ComposeExampleIT` (CI job `Service path (Docker)`): `/readyz` 200 and the records of `valid` and `dangling-node` equal the CLI path's. Not runnable in the factory job (no Docker daemon); result in the PR's CI run.
- ⏳ AC-15: `ComposeExampleIT.aWrongAllowlistEntryKeepsTheServicesFromBecomingReady`: same job.
- ✅ AC-16: `ReadmeCommandsIT` runs the six marked blocks in a fresh directory with the released `ofe` JAR; the exit-2 block gives `PLUGIN_NOT_ALLOWED`; the report verifies with off-core and evaluates FIT for `valid` (7.6 s in `verify`).
- ✅ AC-17: relative links and anchors (GitHub's rules, also into `docs/operations.md` and `CHANGELOG.md`) resolve; external links not fetched.
- ✅ AC-18: `.github/scripts/docs-only` returns `false` for a change to `README.md` and still `true` for `CHANGELOG.md` only (tried in a scratch repository); `ci.yml` runs `ComposeExampleIT` in the Docker job; `docs/operations.md` section 1 describes the narrowed patterns.
- ✅ AC-19: `docs/design-system.md` README section updated (order, markers, rules); runbook "New OFE release" names the README and `deploy/compose.yml` (`theRunbookNamesTheReadmeAndTheComposeExample`).
- ✅ AC-20: `./mvnw -B verify` green on Java 21 with the new tests, all five checks of `.factory/setup.json` green; main code unchanged, so coverage and forbidden-apis unaffected. Java 25 runs in CI.

## Edge Cases
- ✅ EC-1: figures were recorded (section 13, commit `550ec74`); taken verbatim.
- ✅ EC-2: OFE 0.2.0 documents `checkWorkerMaxHeap` and `pluginAllowlist` (`ofe assess --help`, off-engine v0.2.0 `docs/operations.md`).
- ✅ EC-3: README and Compose follow the pinned 0.2.0; `ReadmeTest` and `ComposeExampleTest` fail on another tag; the runbook names both files.
- ✅ EC-4: the README shows a wrong entry exiting 2 with `PLUGIN_NOT_ALLOWED` and says to take the new entry from `ofe checks list` (run by `ReadmeCommandsIT`).
- ✅ EC-5: without `-Dofe.e2e.service=true` `ComposeExampleIT` is skipped with a message naming the CI job; README tests still run.
- ✅ EC-6: commands are POSIX shell; one sentence points to WSL, Git Bash and `mvnw.cmd`.

## Bugs
None found.

## Security
- No secret, key or token committed: the README's keys are generated by the commands, `ComposeExampleIT` generates the signing key with the image at test time; gitleaks clean on every commit.
- The example never generates the signing key at start, runs the runner without network or secrets, and pins the plug-in by SHA-256.
- The signing key file must belong to uid 10001 with mode 0600 (`ofe serve` refuses others-readable keys); the README generates it that way.

## Automated Tests
- Unit: `ReadmeTest` (10), `ComposeExampleTest` (9). Integration/E2E: `ReadmeCommandsIT` in every `verify`; `ComposeExampleIT` (3) and the refactored `ServicePathIT` in the CI Docker job.

## Screenshots
None: no UI.
