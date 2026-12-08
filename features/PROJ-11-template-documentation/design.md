# Design: PROJ-11 Template Guide and Installation Examples

**Spec:** [spec.md](spec.md)

## A) Components
```
README.md                               the template guide, eleven sections (AC-1 to AC-12)
|                                       runnable blocks marked with an invisible HTML comment
|                                       <!-- readme-test: run --> (exit 0) or
|                                       <!-- readme-test: run, exit 2 --> right before a ```sh block
deploy/compose.yml                      operator example: `ofe serve` + `ofe runner` from
|                                       ghcr.io/open-fitness-framework/off-engine:0.2.0 (AC-13)
deploy/compose.e2e.yml                  comment on the worker count corrected (AC-13)

src/test/java/…/tn/readme/              new test package
+-- Readme                              parses README.md: headings (GitHub anchors), sections,
|                                       links, inline code spans, marked runnable blocks
+-- ReadmeTest       (surefire)         AC-1 section order, no status line; AC-17 relative links
|                                       and anchors, walk-through names (section 10); AC-3 no
|                                       digest in section 2; AC-10 figures equal docs/operations.md
|                                       section 13; AC-12 NOTICE groups; AC-19 runbook names
+-- ReadmeCommandsIT (failsafe)         AC-16: runs the marked blocks in a fresh directory
|                                       (copy of artifacts/, the e2e fixtures, target/<plug-in JAR>,
|                                       an `ofe` wrapper on PATH for the released ofe JAR), checks
|                                       every block's exit, verifies the assess report with off-core
+-- ComposeExampleTest (surefire)       AC-13 static checks of deploy/compose.yml (image tag equals
                                        off-engine.version, runner settings, sizing rule, mounts :ro,
                                        secret, allowlist, example.org placeholders, no secret value)

src/test/java/…/tn/e2e/
+-- Services                            shared Compose/job-API helper extracted from ServicePathIT
+-- ServicePathIT                       unchanged behaviour, now uses Services
+-- ComposeExampleIT (failsafe, Docker) AC-14, AC-15: deploy/compose.yml + a test override file
                                        (src/test/resources/compose/compose.example-test.yml)
                                        with test values, host network and the test CA

.github/workflows/ci.yml                job "Service path (Docker)" also runs ComposeExampleIT
.github/scripts/docs-only               README.md is no longer documentation-only (AC-18)
docs/operations.md, docs/design-system.md, CHANGELOG.md   AC-18, AC-19
```

## B) Data Model
No stored data.
- **Runnable block:** a fenced `sh` block directly after the marker comment; the marker states the expected exit (default 0). Each block runs as one `sh -eu` script in the same fresh directory, in README order; files carry over between blocks, shell variables do not (so every block is self-contained). Lines starting with `./mvnw` are never run (the test already has the packaged JAR).
- **Fresh directory** of the README test: `artifacts/` (copy), `src/test/resources/fixtures/e2e/` (copy), `target/off-checks-inspire-tn-<version>.jar` (copy), `bin/ofe` (a wrapper that runs `java -jar target/ofe/ofe.jar` of the build) first on `PATH`. The README's CLI path works from the root of a working copy after `./mvnw -B package`, writing only below `target/local/`.
- **Compose example inputs** (environment variables, all required, with messages): `OFE_PLUGIN_SOURCE` (host plug-in directory), `OFE_ARTIFACT_SOURCE` (host artifact directory), `OFE_SIGNING_KEY_SOURCE` (host key file, outside the repository), `OFE_PLUGIN_ALLOWLIST` (`sha-256:<hex>`). Issuer, public base URL and gateway settings are inline `example.org` placeholders.

## C) Technical Decisions
- **Markers as HTML comments:** invisible on GitHub, plain Markdown stays readable. The test fails if a marker is not followed by a fenced block, and if there is no marked block with `ofe assess`.
- **`ofe` as a command:** the README tells readers to put a one-line wrapper (`java -jar …/ofe-0.2.0.jar "$@"`) on their `PATH` (not run). The test provides the same wrapper for the build's copy of the released JAR, so the README never depends on a download.
- **Allowlist entry from `ofe checks list`:** the README writes the entry (`sha-256:…` from the JAR line of `ofe checks list`) to `target/local/plugin-allowlist` and uses that file in `ofe assess --plugin-allow` and for `OFE_PLUGIN_ALLOWLIST`. A block with a wrong entry demonstrates `PLUGIN_NOT_ALLOWED` (exit 2, EC-4).
- **Signing key as a Compose secret:** `ofe serve` refuses a key file readable by others (`KEY_FILE_PERMISSIONS`) and runs as uid 10001, and Compose bind-mounts file secrets with their host owner and mode. So the key file must be owned by 10001 with mode 0600: the README generates it with the image itself (`docker run --user 10001:10001 … ofe keys generate`) into a directory outside the repository. ComposeExampleIT does the same into a test directory (mode 0777, so uid 10001 can write; the test cannot chown).
- **Runner sizing (AC-13):** off-engine 0.2.0's rule: runner process (`-Xmx512m` + ~150 MiB) + workers × (`checkWorkerMaxHeap` 1 GiB + ~150 MiB) = 662 MiB + 1,174 MiB ≈ 1.8 GiB ≤ 2 GiB for one plug-in worker; a profile that also uses built-in checks needs a second worker (~1.2 GiB more), stated in a comment. `cpus: 2.0` as the design target.
- **Test override file** for ComposeExampleIT: host network for `ofe` (the test's JWKS and HTTPS server run on loopback), `ports: !reset []`, test issuer and gateway values, download allowlist `localhost` and the CA file. `deploy/compose.yml` itself is not changed by the test.
- **AC-15:** the same project started with a wrong `OFE_PLUGIN_ALLOWLIST`: `up --wait` must fail (the runner exits 2 and never becomes healthy), `/readyz` never 200, and the Compose logs name `PLUGIN_NOT_ALLOWED`.
- **Figures (AC-10):** copied verbatim from `docs/operations.md` section 13; `ReadmeTest` checks the date, commit and every wall-time and memory figure of that table appear in section 9.
- **AC-18:** `docs-only` treats only `docs/**`, `features/**` and root `*.md` other than `README.md` as documentation; `deploy/compose.yml` already is not.

## D) Dependencies
None new. Test code only (JUnit, AssertJ, off-core as before).

## E) Backend Needed?
No.

## F) Operations
- **New dependencies → health check:** none (no service)
- **New state → `state`:** none
- **New secrets (names only):** none; the example's signing key is the operator's own file; test keys are generated at test time
- **Feature flag:** none
