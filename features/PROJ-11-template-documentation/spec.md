# PROJ-11: Template Guide and Installation Examples

**Status:** Planned
**Created:** 2026-12-08

## Dependencies
- PROJ-9 (example profile and end-to-end tests): the example profile, the eight fixtures (the valid base and seven variants), the derived-image Dockerfile, the pinned OFE version and `CHANGELOG.md`, the CLI test support with the released `ofe` JAR and the CI job with Docker
- PROJ-3 (plug-in wiring): the test-only sample plug-in that the walk-through starts from
- PROJ-10 and PROJ-14: the measured figures of the first full run on `main` after PROJ-14 (`docs/operations.md`, section 13)
- The OFE release pinned by PROJ-9 must contain off-engine PROJ-19 (plug-in manifest), PROJ-20 (check workers, `checkWorkerMaxHeap`) and PROJ-21 (plug-in allowlist); all three are in off-engine 0.2.0 (released 2026-12-08)

## User Stories
- As a plug-in author, I want a README that takes me from copying this repository to my first own check, so that I can build my own plug-in from the README and this repository alone.
- As an operator, I want installation examples for the CLI and for `ofe serve` with the check runner that work as written, with the memory the runner needs and an honest statement of what plug-in code can reach, so that I can install the plug-in safely.
- As a profile author, I want the definitions, where their digests come from, the pinned artifacts and an example profile in one place, so that I can write a profile without reading the code.
- As the maintainer, I want the README's commands, the Compose example and the README's links tested, so that the guide cannot drift from the code.

## Out of Scope
- Downloading the JAR and the artifacts archive from GitHub Releases, Maven Central coordinates, verifying signatures and attestations: PROJ-12 adds them to the README with the first release
- Publishing the definitions to the OFC (PROJ-13)
- A script that renames or generates a new plug-in project
- A published derived image (PRD non-goal); changes to the OFE
- Measuring the design target in the runner's worker layout (a later change to PROJ-10)
- `CONTRIBUTING.md`, `SECURITY.md`, a documentation website
- How consumers verify and evaluate reports beyond pointing to off-core

## Acceptance Criteria

**README content** (English, for plug-in authors, operators and profile authors)
- [ ] AC-1: Given `README.md`, then it has these sections in this order: (1) what the plug-in checks and what it does not say; (2) using the checks in a profile; (3) layout of the repository; (4) build; (5) manifest and digests; (6) tests; (7) installing in an OFE; (8) trust; (9) measured limits; (10) replacing the checks with your own; (11) third-party files and their terms. The "project initialized" status line is gone.
- [ ] AC-2: Given section 1, then it names the four checks and what each assesses, says that the plug-in produces evidence and never decides fitness, and states what the reports do not say: no statement of INSPIRE compliance, no other TN subthemes, nothing fetched at check time.
- [ ] AC-3: Given section 2, then it has a table of the four definitions with id, version, kind (test or measurement), one sentence on what each assesses and the parameters it takes; it says where the digests come from (the plug-in manifest and `ofe checks list --json`) and contains no digest itself; it explains the pinned artifacts listed in `artifacts/artifacts.json` and how a profile names them by `ArtifactRef`; and it presents PROJ-9's example profile with one sentence per requirement and the fixture that breaks it.
- [ ] AC-4: Given section 3, then it shows the top-level directories and the main packages, and marks which are generic and reusable for any GML-based check (`tn.gml`, `tn.evidence`) and which are specific to these checks.
- [ ] AC-5: Given section 4, then it describes `./mvnw -B verify` and what it enforces (formatting, Error Prone with NullAway, forbidden-apis, tests, coverage, Javadoc), the shaded JAR with bundled libraries relocated under `.shaded`, `off-engine-spi` and `off-core` in `provided` scope, and that the JAR is reproducible (the same commit gives the same SHA-256).
- [ ] AC-6: Given section 5, then it describes the plug-in manifest (format v1), the service file and the test that keeps them consistent with the classes, the definition pins, and why a definition's bytes never change once released.
- [ ] AC-7: Given section 6, then it lists the kinds of tests (unit, integration through `off-engine-core`, end-to-end with the released `ofe` JAR, the service path in CI, the scaled budget tests, the performance job) and how to run each one.
- [ ] AC-8: Given section 7, then it shows: installation from a locally built JAR (the plug-in directory and `artifacts/` as the artifact directory); the CLI path (generating a signing key, `ofe checks list` with the JAR's SHA-256, `ofe checks list --verify`, `ofe assess` with the example profile on the `valid` fixture); `ofe serve` with the runner through `deploy/compose.yml` (AC-13), including how to get the plug-in allowlist entry from `ofe checks list` and why the plug-in and artifact directories must have identical bytes in both containers; PROJ-9's derived image as the alternative; and the minimum supported OFE version, as in `CHANGELOG.md`.
- [ ] AC-9: Given section 8, then it says what runs where: on the CLI and with `checks.runner=local` all plug-in code runs in the process that holds the signing key (the OFE warns with `checks.plugins_in_process`); with `ofe serve` and the runner, the OFE reads only the manifests and plug-in code runs only in fresh check workers in the runner, which has no network and no secrets; OFE releases without PROJ-19 (0.1.0 included) load plug-in code in the OFE process even with the runner; the allowlist limits the OFE to the exact JAR builds named; installing a plug-in JAR is a trust decision.
- [ ] AC-10: Given section 9, then it states the design target (1 million road links, about 5 GB of GML), PROJ-10's measured figures with date and commit exactly as recorded in `docs/operations.md` section 13, and the runner sizing of AC-13 with off-engine's sizing rule; it says plainly that the runner sizing is calculated from those figures and not measured in the runner, that a profile whose reference statement indexes every identifier (PROJ-14's worst case) needs a larger worker heap, and that a profile that also uses the OFE's built-in checks needs a second worker in the runner container.
- [ ] AC-11: Given section 10, then it walks a plug-in author through five steps: copy the repository (GitHub's "Use this template" where the repository is marked as a template); rename the Maven coordinates, the base package and every check and definition id, moving them under the author's own domain and never under `open-fitness-framework.org`, with every place the ids appear (manifest, service file, definition pins, check classes); remove what belongs to INSPIRE TN (the four checks, their definitions, the vendored artifacts, the fixtures, the performance dataset, the `NOTICE` entries); keep the build, the quality gates, CI and the test support (engine harness, manifest consistency test, definition pins, JAR content rules); and add a first check starting from PROJ-3's sample plug-in.
- [ ] AC-12: Given section 11, then it lists each group of vendored third-party files with its source and terms, as in `NOTICE`, and points to `NOTICE`.

**Compose example**
- [ ] AC-13: Given `deploy/compose.yml`, then it runs `ofe serve` and `ofe runner` from the released OFE image at the version PROJ-9 pins and contains:
  - the runner settings the OFE documents: no network, read-only root filesystem, no capabilities, `no-new-privileges`, the shared job volume; the runner process at a 512 MiB heap, `checkWorkerMaxHeap` at 1 GiB and the runner container at 2 GiB of memory, following off-engine's sizing rule for one check worker per job (off-engine 0.2.0 starts one worker per Java source that a job's statements use, so a job that uses only this plug-in's checks, as the example profile does, starts no worker for the OFE's built-in checks; a profile that also uses built-in checks needs one more worker, about 1.2 GiB more, which a comment in the file says; the comment in `deploy/compose.e2e.yml` that counts a built-in worker for the example profile is corrected to match);
  - the plug-in directory and `artifacts/` mounted read-only into both containers;
  - the signing key as a Compose secret read from a file outside the repository, never generated at container start;
  - the plug-in allowlist in both containers, set to the JAR's SHA-256;
  - every other setting (issuer, gateway, public base URL) as an `example.org` placeholder with a one-line comment, and no secret value.
- [ ] AC-14: Given the CI job with Docker of PROJ-9, when `deploy/compose.yml` is started with a locally built JAR, its SHA-256 as the allowlist entry, a signing key generated by the test and test values for the gateway (the test may add a Compose override file for its test values, networking and test CA, as PROJ-9's service path needs for the gateway's JWKS and the HTTPS data server; `deploy/compose.yml` itself stays the operator example), then `/readyz` answers 200, and the `valid` and `dangling-node` fixtures assessed through the job API with the example profile give the same records as the CLI path, apart from ids, times and signatures.
- [ ] AC-15: Given the same job, when `deploy/compose.yml` is started with an allowlist entry that does not match the JAR, then the services do not become ready and the logs name `PLUGIN_NOT_ALLOWED`, so the example's allowlist is shown to take effect.

**Tested guide**
- [ ] AC-16: Given every command block of the README marked as runnable (the CLI path of AC-8), when `./mvnw -B verify` runs, then a test reads these blocks from the README itself and runs them in the order written, in a fresh directory, with the released `ofe` JAR, the packaged plug-in JAR, the example profile and the fixtures; each command exits as the README says, and the `ofe assess` command writes a report that off-core verifies. Commands that build the project (`./mvnw …`) are not run by this test.
- [ ] AC-17: Given `README.md`, when `./mvnw -B verify` runs, then every relative link and anchor in it leads to an existing file or heading (anchors as GitHub forms them), and every path, package and class the walk-through of AC-11 names exists; external links are not fetched.
- [ ] AC-18: Given a change to `README.md` or `deploy/compose.yml`, then CI does not treat it as documentation-only: the Java checks and the job of AC-14 run; `docs/operations.md` describes the narrowed documentation-only patterns.

**Documents and build**
- [ ] AC-19: Given the README as built, then it follows the README section of `docs/design-system.md` (updated with this spec); given `docs/operations.md`, then the runbook "New OFE release" also names the README and `deploy/compose.yml`.
- [ ] AC-20: Given `./mvnw -B verify` on Java 21 and 25, then the tests of AC-16 and AC-17 run in it, every check in `.factory/setup.json` is green, and the coverage gates and forbidden-apis still hold for the main code.

## Edge Cases
- EC-1: PROJ-10's figures after PROJ-14 are not yet recorded in `docs/operations.md` when this feature is built → the factory asks instead of writing figures of its own or leaving the section empty.
- EC-2: The OFE release pinned by PROJ-9 lacks `checkWorkerMaxHeap` or the plug-in allowlist → the factory asks; the example never falls back to settings the pinned release does not document.
- EC-3: A newer OFE release appears while this feature is built → the README and the Compose example follow PROJ-9's pinned version; upgrading follows the runbook "New OFE release".
- EC-4: An operator builds the JAR from another commit → its SHA-256 differs and the OFE stops with `PLUGIN_NOT_ALLOWED` naming the file; the README says to take the new entry from `ofe checks list`.
- EC-5: A local machine without Docker → the test of AC-14 and AC-15 is skipped with a message that names the CI job; the tests of AC-16 and AC-17 still run.
- EC-6: Readers on Windows → the commands are POSIX shell, and one sentence points Windows users to WSL or Git Bash (and `mvnw.cmd` for the build).

## Technical Requirements (optional)
- No secret, private key or token is committed; keys are generated at test time.
- The README stays readable as plain Markdown on GitHub; the runnable markers do not show in the rendered page.
- No new runtime dependency of the plug-in; test-scope tooling only.

## Open Questions
- [ ] _none_

## Product Decisions
- Scope: the README as the template guide, an operator Compose example beside PROJ-9's derived image, and installation from a locally built JAR. Release downloads, Maven coordinates and signature verification come with PROJ-12, which is built after this feature, so the README never describes downloads that do not exist yet (2026-12-08).
- The guide is tested: the CLI commands are read from the README and run in every build, the Compose example runs in the CI job with Docker, links and the walk-through's names are checked; a change to the README is no longer documentation-only (2026-12-08).
- The operator example mounts the plug-in and artifact directories read-only into both containers, takes the signing key from a secret file outside the repository and never generates it at start (reports must stay verifiable with the published key), sets the plug-in allowlist to the JAR's SHA-256 as off-engine recommends for third-party plug-ins, and marks every other setting as an `example.org` placeholder (2026-12-08).
- Runner sizing: runner process 512 MiB, `checkWorkerMaxHeap` 1 GiB (off-engine's default), runner container 2 GiB, which matches the PRD's 2 GiB runner limit; the README states that this is calculated from PROJ-10's figures with off-engine's sizing rule, not measured in the runner. Measuring the worker layout is a later change to PROJ-10 (2026-12-08).
- Replacing the checks is a five-step walk-through without a script, starting from PROJ-3's sample plug-in; the generic GML reading and evidence packages are marked as reusable (2026-12-08).
- A section for profile authors comes second: the definitions with ids, versions and kinds, where to get the digests (never copied into the README, so it cannot go stale), the pinned artifacts and the example profile. The design system's README order gains this section (2026-12-08).
- Commands are POSIX shell, with one sentence for Windows users (2026-12-08).
