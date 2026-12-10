# Operations: off-checks-inspire-tn

> Created by `/init` on 2026-12-07. Basis: the Software Factory operations conventions (`conventions/README.md` in the factory repo).
> **off-checks-inspire-tn is a check plug-in and is not deployed as a service.** It reaches its users as a plug-in JAR with an artifacts archive on GitHub Releases and as a Maven artifact on Maven Central. It runs inside an OFE (CLI, or `ofe serve` with the check runner) that someone else operates. The service parts of the convention (environments, tiers, state, backup, health, observability, watchdog, flags) do not apply. Every deviation is listed under "Deviations" below with a reason.
> **Never put secret values here**, only their names.

## 1. Environments and placement

| Environment | Where | Trigger | Data |
|---|---|---|---|
| test | GitHub runner (CI only), Java 21 and 25; the service path of the end-to-end tests with Docker (job `Service path (Docker)`, PROJ-9) | every PR, push to `main` (PROJ-2, PROJ-9) | synthetic TN Road fixtures in `src/test/resources/fixtures/`, the vendored artifacts and the example profile in `artifacts/`, a generated performance dataset (scaled down); for the end-to-end tests signing keys, a test gateway JWKS and token and an HTTPS test CA generated at test time |
| performance | GitHub-hosted runner (`ubuntu-latest`), the assessment in a container of 2 CPUs and 2 GiB, then one job through `ofe serve` and the check runner of `deploy/compose.yml` (PROJ-15); or a local machine with Docker (the runner layout on Linux only); at the small size also in the CI job `Service path (Docker)` | by hand for any branch (`.github/workflows/performance.yml`, `workflow_dispatch`), and called by the release workflow (PROJ-12) before anything is published; locally `scripts/performance` (PROJ-10) | the design-target dataset generated at run time from a fixed seed: 1 million road links, 850,000 nodes, 4 million network properties, 5.05 GB in 97 files, valid and with planted defects; never committed, digests recorded in `src/test/resources/performance/datasets.json` |
| staging | – (none) | – | – |
| production | – (none). Releases go to **GitHub Releases** and **Maven Central** | release tag `v*` with approval on the GitHub environment `release` (PROJ-12) | – |

**Documentation-only changes** (every changed file is in `docs/**`, `features/**` or a `*.md` file in the repository root other than `README.md`) skip the expensive work, decided 2026-12-07, as in off-core; narrowed 2026-12-08 by PROJ-11:
- `ci.yml` still starts both `Checks (Java …)` jobs, because they are required status checks; a workflow-level path filter would leave them pending and block the merge. Their first step (`.github/scripts/docs-only`) compares the change with the PR's base or the previous commit on `main`; for a documentation-only change, Java setup, cache, all checks and the JaCoCo upload are skipped and the jobs report success after a few seconds. Anything else in the diff, or a case the script cannot decide (new branch, missing base), runs everything.
- Safe because no build step or test reads these files: the build copies `LICENSE` (and later `NOTICE`) into the JAR, which are not Markdown and not filtered, and `artifacts/` is not filtered either. A later feature whose tests read a filtered file narrows the patterns in the same PR. `release.yml` (tags, PROJ-12) is not filtered.
- **`README.md` is not documentation-only** (PROJ-11): `ReadmeTest` checks its sections, links, anchors, the walk-through's names and the figures of section 13, and `ReadmeCommandsIT` runs its runnable commands, so a change to it runs both `Checks (Java …)` jobs and the job `Service path (Docker)`. `deploy/compose.yml` was never documentation-only (it is outside the patterns) and is started by `ComposeExampleIT` in `Service path (Docker)`. The other root `*.md` files (`CHANGELOG.md`, `CLAUDE.md`) are still skipped: `ReadmeTest` reads only the minimum OFE version from `CHANGELOG.md`, and a change there that drops it fails on the next non-documentation change.

**End-to-end tests with the released OFE (PROJ-9).** Two paths:
- *CLI path*, in every `./mvnw -B verify` (both `Checks (Java …)` jobs and `factory-verify`): `CliPathIT` starts the runnable `ofe` JAR of the pinned OFE version (`org.open-fitness-framework:off-engine-cli:<version>:jar:all`, copied by Maven into `target/ofe/ofe.jar` at build time) as a separate process: `ofe checks list --json`, `ofe checks list --verify` and `ofe assess` of the eight fixtures in `src/test/resources/fixtures/e2e/` with the example profile `artifacts/profiles/inspire-tn-road-routing-1.json`; the reports are verified and evaluated with off-core (FIT / NOT_FIT).
- *README commands* (PROJ-11), in every `./mvnw -B verify`: `ReadmeCommandsIT` reads the blocks of `README.md` marked `<!-- readme-test: run -->` and runs them in order with `sh -eu` in a fresh directory (copies of `artifacts/`, the end-to-end fixtures and the packaged JAR in `target/`, and an `ofe` wrapper for `target/ofe/ofe.jar` on `PATH`); every block must exit as its marker says (`, exit 2` for the allowlist example), and the report of `ofe assess` must verify and evaluate with off-core.
- *Service path*, in its own job `Service path (Docker)` of `ci.yml` (not a required status check; skipped for documentation-only changes like the checks): `ServicePathIT` with `-Dofe.e2e.service=true` builds the derived image (`deploy/derived-image/Dockerfile`: the released OFE image plus the plug-in JAR in `/opt/ofe/plugins` and `artifacts/` in `/opt/ofe/artifacts`), starts `ofe serve` and `ofe runner` from it with `deploy/compose.e2e.yml` (the runner settings of the pinned OFE release: no network, no secrets, read-only root filesystem, shared job volume; a signing key generated at container start), waits for `/readyz` 200 and assesses the `valid` and `dangling-node` fixtures through the job API; their records must equal the CLI path's. The test serves the gateway JWKS and the fixtures (HTTPS with a CA generated at test time) on the runner's loopback, so the `ofe` service uses the host network. In the same job `ComposeExampleIT` (PROJ-11) starts the operator example `deploy/compose.yml` from the released OFE image with a locally built JAR in a read-only plug-in directory, its SHA-256 as allowlist entry, a signing key generated by the test with the image (uid 10001, mode 0600) as the Compose secret, and a test override file (`src/test/resources/compose/compose.example-test.yml`: test issuer and gateway, host network, test CA); `/readyz` must answer 200 and the `valid` and `dangling-node` fixtures must give the CLI path's records. Started again with a wrong allowlist entry, the services must not become ready and the logs must name `PLUGIN_NOT_ALLOWED`. Without `-Dofe.e2e.service=true` (and on a machine without Docker) the test is skipped with a message naming the CI job. The factory's job image has no Docker daemon, so the factory proves this path only on GitHub.

Server provisioning: none. No domain of its own.

## 2. Orchestration tier

- **Tier:** none (not deployed as a service).
- **Reason:** the plug-in is a JAR that operators put into the plug-in directory of their OFE, which brings its own operations (off-engine `docs/operations.md`).
- **Target tier later:** none.

No environment runs on the factory server, so no capacity calculation is needed.

## 3. State, backup and restore

**State:** none. The plug-in has no database, no volumes and no files of its own at runtime.

- At runtime the checks read the snapshot files and the pinned artifacts the OFE hands them and write evidence only into their output directory, which belongs to the OFE's job. Caches (compiled schema set, codelists, object index) live only inside one `execute` call.
- No temporary files outside the output directory (no `java.io.tmpdir`, no spill files), no static caches and no other global mutable state that carries data from one `execute` call to the next. If a later feature needs to spill the object index to disk for the design target, it writes into the job's output directory and deletes it before returning, and that feature's spec records it here.
- Build output (`target/`), the generated performance dataset and the local Maven repository are build-time files, not runtime state.
- **Source of truth:** the GitHub repository. Released artifacts are immutable on Maven Central; GitHub Release assets are not replaced once published.
- **Offline copy of the release signing key (GPG):** the plug-in is signed with the same OFF release signing subkey as off-core and off-engine. The primary key exists only in the offline copy named in off-core's `docs/operations.md`, section 3; CI only holds the signing subkey.
- **Staging data:** not applicable.

## 4. Health

None. A plug-in has no endpoints; `/livez`, `/readyz` and `/health` belong to the OFE. The OFE refuses to start when the plug-in JAR, its manifest or a definition digest is wrong, which is the operator's health signal.

The equivalent of a health check for this project is the CI run on `main` (all checks green on Java 21 and 25) and the Dependabot and vulnerability alerts.

## 5. Observability and watchdog

- **Logs and host metrics:** off (no host). The checks themselves do not log; they report through results, limitations and evidence.
- **App metrics (`/metrics`):** off (no process of its own).
- **Watchdog:** none (no heartbeat, no backup, no restore test).
- **GitHub Actions probe:** off.
- **External HTTP check:** none.

Instead:
- **CI failures on `main`** notify the maintainers through GitHub (PROJ-2).
- **Dependabot alerts and security updates:** vulnerable dependencies appear as alerts and PRs; version update PRs come from `.github/dependabot.yml` (PROJ-2).
- **Security reports** through GitHub private vulnerability reporting (section 11).

## 6. Secrets

No Infisical project: no runtime and no hosts. The only secrets are for releasing (PROJ-12) and for publishing the definitions to the OFC (PROJ-13, below). The release component of factory-pipelines reads them only in its publish job, which is bound to the environment `release` and runs after the approval; `.github/workflows/release.yml` passes them to the publish stage **by name** (never `secrets: inherit`, which delivers empty environment secrets to a workflow of another owner). The build stage, the gates and the notes job see none of them. The same set as off-core and off-engine:

| Name | Where | Purpose, as the component reads it |
|---|---|---|
| `MAVEN_CENTRAL_USERNAME`, `MAVEN_CENTRAL_TOKEN` | environment `release` | name and password of a Central Portal **user token**, two secrets (not `name:password` in one; the preflight rejects that) |
| `GPG_PRIVATE_KEY` | environment `release` | the OFF release **signing subkey only**, ASCII-armoured (`gpg --armor --export-secret-subkeys <subkey-id>!`); signing subkey `FA96 7C1E 7E00 CA31 31B9  4679 5B92 A2F0 976C B5E6` of the primary key `73FF 89DD 9C8A 54E2 897E  9DC3 71DC B092 6F01 622E` |
| `GPG_PASSPHRASE` | environment `release` | its passphrase; the preflight makes a test signature with it |
| `RELEASE_APP_CLIENT_ID`, `RELEASE_APP_PRIVATE_KEY` | organisation or repository secrets, **not** the environment (optional) | the organisation's GitHub App for releases (`contents: write`, `pull-requests: write`): the next-snapshot pull request is opened with its token, so its checks start on their own. Without them the workflow token opens it, and its checks start only after closing and reopening it |

The organisation-managed workflows `.github/workflows/tf-*.yml` (autosquash, conventional commits, secret scan; "do not change manually", rolled out by the organisation's Terraform) use secrets the organisation provides, not this project: `WE_HELPER_GITHUB_APP_ID`, `WE_HELPER_GITHUB_PRIVATE_KEY` (app token for `/autosquash`; the workflow falls back to `GITHUB_TOKEN` without them) and `SLACK_EXPOSED_SECRETS_WEBHOOK` (alert of the secret scan). This project neither sets nor rotates them.

GitHub Release assets and attestations are published with the workflow's `GITHUB_TOKEN`.

Publishing the definitions to the OFF Catalogue (OFC, PROJ-13) uses one secret and one variable:

| Name | Where | Purpose |
|---|---|---|
| `OFC_PUBLISHER_TOKEN` | secret of the environment `ofc` (deployments limited to tags `v*`, no required reviewer) | a gateway token of the OFC with the publisher role, for the OFF project's publisher identity (the one that publishes off-engine's artifacts), so that every `open-fitness-framework.org/defs/…` id has one owner. Read only by the job "Publish the definitions" of `.github/workflows/ofc-publish.yml` and handed only to its publisher step; sent only to `OFC_BASE_URL`, only with `GET v1/publisher` and the uploads, never with the look-ups; `release.yml` passes no secret |
| `OFC_BASE_URL` | repository variable (not a secret) | the OFC's base URL, `https://` and ending with `/`. Not set: a release ends its OFC job with a notice and publishes nothing; a manual run fails |

Test fixtures contain no secrets; test keys for report verification are generated at test time and never committed as real keys.

## 7. Feature flags

- **OpenFeature + flagd:** not applicable. A plug-in has no runtime flags; a check that is not finished is not listed in the manifest or the service file.

## 8. Additional requirements

| Requirement | Decision |
|---|---|
| No network, no processes in checks (SPI rules, briefing §3.1) | forbidden-apis rules on the main classes (`src/build/forbidden-apis.txt`) and a test that runs the checks without network; XML parsers hardened (no DTDs, no external entities, no XInclude, no external schema loading) |
| External references in the data and the artifacts (`xsi:schemaLocation`, schema `import` locations such as `inspire.ec.europa.eu/schemas/…`, codelist registry URIs in `xlink:href`, references to objects outside the snapshot) | never fetched at check time. Schema imports resolve only from the pinned schema bundle (`LSResourceResolver`, `ACCESS_EXTERNAL_*` empty); codelist URIs are compared as identifiers with the pinned codelist snapshots; references outside the snapshot are counted and reported, not resolved (decided per definition in PROJ-5 to PROJ-7). Network access happens only at build and release time (Maven Central, GitHub, the OFC in PROJ-13) |
| Runtime state (section 3) | none: no files outside the output directory, no caches across `execute` calls; a feature that needs more records it in section 3 in its own PR |
| Trust model (off-engine PROJ-19) | the JAR carries the plug-in manifest from the start, and a test keeps manifest, service file and classes consistent. The README states that in OFE releases without PROJ-19 the OFE process runs plug-in code next to the signing key, and that with PROJ-19 and the runner plug-in code runs only in the runner |
| OFE version | built against OFE 0.3.0 (released 2026-12-10; 0.2.0, the first release with PROJ-19, since PROJ-9), the minimum supported version (`CHANGELOG.md`, `docs/stack.md`): with the check runner it gives every statement its full check timeout and runs check workers with the optimizing JIT compiler (off-engine #97, #98); `off-engine-spi`, `off-engine-core`, the `ofe` JAR of the end-to-end tests and the image tag of `deploy/derived-image/Dockerfile` use the same version (`DerivedImageTest`); PROJ-12 releases on that pin; no release of the plug-in on 0.1.0 |
| Limits | design target 1 million road links (about 5 GB of GML, up to 100 files) per check within 10 minutes on 2 CPUs and 2 GiB runner memory; scaled-down run in CI (`PerformanceScaledIT`, 100,000 links, and the per-check budget tests), full run before each release (PROJ-10, section 13); measured figures in the README. The full run holds itself to 2 CPUs and 2 GiB with a container (`docker run --cpus 2 --memory 2g --memory-swap 2g`), because GitHub's hosted runners have more |
| Data protection (GDPR) | the plug-in stores nothing outside the job; evidence holds identifiers, positions, counts and measured numbers, never attribute values or element text; the same applies to exception messages and test output (the checks do not log) |
| Third-party files | INSPIRE schemas (EU, CC BY 4.0 under Decision 2011/833/EU), OGC GML 3.2.1 (OGC Software License), W3C `xlink.xsd` (W3C Document License), ISO 19139 schemas (© ISO, all rights reserved) and INSPIRE registry codelists (CC BY 4.0, © European Union) vendored unmodified in `artifacts/`, with source, terms and retrieval date in `NOTICE`. The terms of these two groups were recorded on 2026-12-09, after the release 0.1.0 (its notes say they were still being clarified). The ISO 19139 schemas are redistributed under the exception in ISO's copyright notice for what is "required in the context of its implementation": the checks need local copies to validate offline. That covers the plug-in's own distribution (this repository and the artifacts archive of each GitHub Release), which offers them as no schema location for others; ISO was not asked. **It does not cover another copy at a new URL, the OFC included:** a feature that publishes the schema bundle to the OFC leaves the ISO 19139 files out of it or first gets ISO's written permission; the other groups and the codelists can go with their notices and attribution. If ISO objects, the ISO group is downloaded by a script and checked against its pinned digest instead of being vendored. Such a script runs at build or installation time, never at check time: the OFE still hands the checks only pinned artifacts from its artifact directory |
| Maven Central publishing rules (sources, javadoc, signatures, complete POM metadata) | POM metadata in `pom.xml` since `/init`; the profile `release` builds sources and javadoc JARs (with `META-INF/LICENSE`) and the CycloneDX SBOM; the release component checks the staged files, signs them after the approval and uploads one bundle to the Central Portal (PROJ-12) |
| Reproducible builds | `project.build.outputTimestamp` in `pom.xml` since `/init`; the shaded JAR is reproducible (PROJ-3) |
| Supply chain | Dependabot for Maven and Actions (PROJ-2); actions pinned to commit SHAs; no bundled runtime library (a later one is shaded and relocated); `CODEOWNERS` requires owner review for `.github/`, `.factory/`, `.mvn/`, `pom.xml`, `artifacts/` and the plug-in manifest |
| Java versions | minimum Java 21 (`maven.compiler.release`, enforcer), tested on 21 and 25 in CI (PROJ-2) |
| Quality gates | `./mvnw -B verify`: Spotless, Error Prone + NullAway, `-Xlint:all -Werror`, tests, JaCoCo (≥ 90 % line, ≥ 85 % branch), javadoc with doclint, forbidden-apis, enforcer. The same checks run in `factory-verify` (`.factory/setup.json`) and in CI (PROJ-2) |
| Spec tracking | tracks OFF `0.3-draft` like off-core and off-engine; ambiguities go as issues to `open-fitness-framework/off-specification`, SPI gaps to `open-fitness-framework/off-engine` |
| Availability target, retention, data location | none: no service, no data |

## 9. Deviations from the convention

| What | Instead of the convention | Reason | Date |
|---|---|---|---|
| Deployment | no staging and production, no tier, no hosts | a check plug-in runs inside an OFE operated by someone else | 2026-12-07 |
| Pipelines | project-owned `.github/workflows/ci.yml` (PROJ-2) instead of the `factory-pipelines` caller workflow `delivery.yml`; the release (`release.yml`, PROJ-12) calls the two stages of factory-pipelines' `java-release` component (v0.4.0) with this repository's gates between them | `factory-pipelines` v0.3.2 always builds a container image and starts a test environment, which does not fit a plug-in JAR; `java-release` fits a Maven library and is what off-core and off-engine release on | 2026-12-07, release 2026-12-09 |
| `.factory/delivery.json` | not created; platform check `delivery-config` not used | no delivery pipeline, so no configuration for it | 2026-12-07 |
| Platform specs | only PROJ-1 (conventions check) and PROJ-2 (CI, adapted to Maven); PROJ-3 to PROJ-7 of the platform templates not generated | no health endpoints, deploys, state or runtime to observe | 2026-12-07 |
| Secrets | GitHub environment secrets (`release`) instead of Infisical | only release credentials, used by one workflow; no hosts | 2026-12-07 |
| Feature flags | not applicable | no runtime | 2026-12-07 |
| State, backup and restore | no `state` entries, no backup, no restore test | no runtime state (section 3); the source of truth is the repository, releases are immutable | 2026-12-07 |
| Health | no `/livez`, `/readyz`, `/health` | no process of its own; health endpoints belong to the OFE (section 4) | 2026-12-07 |
| Observability and watchdog | no logs, metrics, heartbeats or incident issues from a runtime | no host and no process; CI on `main`, Dependabot and security reports instead (section 5) | 2026-12-07 |
| Platform checks in `.factory/setup.json` | `format` (Spotless), `build` (`./mvnw -B verify`), `workflows` (actionlint, without the organisation-managed `tf-*.yml`), `reproducible` (two builds, identical JAR, PROJ-2) and `dockerfile` (`.github/scripts/hadolint`: pinned hadolint, `--failure-threshold error`, on `deploy/**/Dockerfile`, PROJ-9), `release-config` (`.factory/release.json` against the schema of the factory-pipelines version `release.yml` calls, PROJ-12) and `release-scripts` (the tests of `scripts/release`, PROJ-12); no `delivery-config`, `compose-test`, `compose` or `helm` | no `.factory/delivery.json`, no deployed image and no Helm chart; `deploy/compose.e2e.yml` is a test environment of the service path, started by `ServicePathIT` in CI, and `deploy/compose.yml` an operator example for others' OFEs (PROJ-11), started by `ComposeExampleIT` in CI; neither is a deployment of this project | 2026-12-07, `dockerfile` 2026-12-08, `release-*` 2026-12-09 |

## 10. Runbooks

- **CI red on `main`:** read the failing check in the job summary of `Checks (Java 21)` / `Checks (Java 25)` (table of all checks with the failing gate) and fix it in a PR. Locally the same table comes from `.github/scripts/run-checks`. Nothing is deployed, so there is nothing to roll back.
- **Check red with `HTTP Status: 429` from `repo.maven.apache.org`:** Maven Central rate-limited the runner; re-run the failed job. Maven retries such requests (`.mvn/maven.config`).
- **PR behind `main`:** the `main` ruleset allows only rebase merges. Update a PR branch with rebase (`gh pr update-branch <n> --rebase`, or "Update with rebase" in the web UI), never with a merge commit. On a factory branch do this only while the factory is not working on it.
- **New OFE release:** in a PR, raise `off-engine.version` in `pom.xml` (SPI, core and the `ofe` JAR together) and the image tag in `deploy/derived-image/Dockerfile` to the same version (`DerivedImageTest` fails otherwise), check that the image is on GHCR, run `./mvnw -B verify` (CLI path) and let the CI job `Service path (Docker)` run, set the base image of the measuring image `scripts/performance-image/Dockerfile` to the runtime base of the new release's image (the last `FROM` of off-engine's `Dockerfile` at its tag, tag and digest; Dependabot proposes no major Java update for it), raise the image tag of the operator example `deploy/compose.yml` and every OFE version in `README.md` (minimum version, `ofe` JAR, image; `ReadmeTest` fails on a stale one), and note the supported OFE versions in `docs/stack.md`, the README and `CHANGELOG.md`. If the new release changes the runner settings or the sizing rule (its `deploy/compose.test.yml` and `docs/operations.md`), follow them in `deploy/compose.e2e.yml`, `deploy/compose.yml` and README sections 7 and 9.
- **Service path red:** read the `ServicePathIT`, `ComposeExampleIT` or `OfcPublishIT` failure and the Compose logs it prints (all services; for `OfcPublishIT` the OFC, PostgreSQL and MinIO, and the publisher's summary). `OfcPublishIT` failing at `docker compose up` with a failed image pull: re-run once; if it fails again, check that every image in `src/test/resources/ofc/compose.yml` can still be pulled (see "New OFC release" on Chainguard's MinIO image). `/readyz` not 200 usually means a runner problem (`RUNNER_MISMATCH`, `PLUGIN_MANIFEST_MISMATCH`, a memory limit); a failed job names its problem code in the job status.
- **New INSPIRE schema or codelist version:** a new pinned artifact with its own `ArtifactRef` next to the old one, a `NOTICE` entry with the retrieval date, the example profile updated in the same PR; old artifacts stay as long as released profiles refer to them.
- **Release (PROJ-12):** see "Release" below.
- **Publishing to the OFC (PROJ-13):** see "Publishing to the OFC" below.
- **Performance run red or "over budget":** open the job summary. *Over budget* without a failure on an unusually slow runner (EC-7): re-run the job; repeated marks are a trend to look at, not a failure. A failure names the layout, the variant and the reason: `CHECK_TIMEOUT`/`CHECK_FAILED` or a memory kill means the checks do not fit 2 CPUs and 2 GiB: never raise the limits, the parallelism or change the data to pass; open an issue with the figures (options: reduce memory or time in the checks, document parallelism 1 for 2 GiB runners, or document a larger runner limit). In the runner layout (PROJ-15) the same holds for `deploy/compose.yml`: never change its limits, `checkWorkerMaxHeap` or `OFE_CHECK_PARALLELISM` to pass; ask with the figures (reduce memory in the checks, one statement at a time in the example, or document a larger worker heap and container). A failed job names its code: `RUNNER_FAILED` (the worker not ready within 60 s, see the runner's log `<variant>-runner-runner.log`), a download problem (`DOWNLOAD_*`, `BINDING_MISMATCH`) points to the helper's data server or the disk. Wrong counts or a digest mismatch point to the generator or a check (see section 13).
- **Bad release:** Maven Central artifacts cannot be deleted, and tags are never moved or deleted. Publish a fixed patch release (prepare, merge, tag, approve, as below); edit the bad version's GitHub Release notes to say what is wrong and which version replaces it, and mark it in `CHANGELOG.md` and the README if users must act. A released definition stays as it is (the record of released definitions); a fix is a new definition version.

### Release

The general flow, the configuration and the recovery rules are in [`java-release/README.md` of factory-pipelines v0.4.0](https://github.com/thorsten-reitz/factory-pipelines/blob/v0.4.0/java-release/README.md) ("Ablauf", "Release", "Eigene Gates"). This section describes what is specific to this repository.

**What a release publishes** (`.factory/release.json`):
- Maven Central: `org.open-fitness-framework:off-checks-inspire-tn:X.Y.Z` with the JAR, sources, javadoc, the CycloneDX SBOM (JSON and XML) and the POM, each signed with the release subkey and with `.md5`/`.sha1`;
- the GitHub Release `vX.Y.Z`: `off-checks-inspire-tn-X.Y.Z.jar` (the bytes on Central), `off-checks-inspire-tn-artifacts-X.Y.Z.tar.gz` (a ready artifact directory: `artifacts/` at the tag plus `NOTICE` and `LICENSE`), the four definition documents, `off-checks-inspire-tn-X.Y.Z-cyclonedx.json` and `SHA256SUMS`, each with a build provenance attestation. All but `SHA256SUMS` come from `scripts/release/assets`.

**Own check and gates.** In the build stage, besides `./mvnw -B verify` on Java 21 and 25 (which includes `ReleasedDefinitionsIT`), `scripts/release/check-ofe-pin` requires the OFE pin to be a release on Maven Central with off-engine PROJ-19 (0.2.0 or later). Between the build and the publish stage two gates run on the tagged commit: **service path** (`ServicePathIT` and `ComposeExampleIT` with Docker, as the CI job) and **performance** (`performance.yml`, the full design target in both layouts, about 30 to 90 minutes; not on pull requests). Each gate rebuilds the plug-in JAR and fails unless its SHA-256 equals the staged JAR's, naming both digests. Only a failure stops the release; an "over budget" mark does not. A failed gate means nothing was published: fix it on `main` and release the next patch version.

**Notes section.** After the component has created the GitHub Release, the job "Release notes section" appends one section between `<!-- off-checks-inspire-tn:details:start -->` and `…:end -->`: the supported OFE versions (the row of `CHANGELOG.md`'s table), the definitions and pinned artifacts with their digests (taken from the released files), this run's performance figures for both layouts with a link to the run, and one sentence per `NOTICE` group whose terms are "NOT YET CONFIRMED". It also attests `SHA256SUMS`, which the component writes after its own attestations. Run again, it replaces its section. In a dry run the section is in the summary and the artifact `release-X.Y.Z-notes-section`, and every unconfirmed group gives a warning.

**Steps of a release:**
1. **Prepare (PR):** on a branch, `scripts/release/prepare X.Y.Z` (optionally `--date YYYY-MM-DD`). It runs the component's preparation at the version `release.yml` calls (CHANGELOG section `[X.Y.Z] - <date>`, version and `project.build.outputTimestamp` in `pom.xml`), then sets the README's `VERSION=` line and adds every definition not yet recorded to `src/build/released-definitions.json` (with `recordedBy: X.Y.Z`). It changes nothing if the version is not `MAJOR.MINOR.PATCH` or `## [Unreleased]` is empty. If `CHANGELOG.md`'s table "Supported OFE versions" marks the version's row "(unreleased)", remove that mark in the same PR; the notes section quotes the row. Commit (`chore(PROJ-12): prepare the release X.Y.Z`), open the PR; its dry run (without the performance gate) must pass; merge it.
2. **Tag** the merge commit on `main`: `git tag vX.Y.Z <commit> && git push origin vX.Y.Z`. Other tag forms, or a commit not on `main`, fail in the first job.
3. **Approve:** when both gates are green, Actions → the run → "Review deployments" → `release`. Without approval nothing is signed, uploaded or attached; the environment's waiting time ends the run (then "Re-run failed jobs" while the artifacts live, 7 days, or the next patch version).
4. **Merge the next-snapshot PR** (`release/next-snapshot-X.Y.Z`, the next patch `-SNAPSHOT` and an empty `## [Unreleased]`) once its checks are green. First add the next version's row to `CHANGELOG.md`'s table "Supported OFE versions" on its branch, marked "(unreleased)" and with the OFE versions of `pom.xml` (for example `| 0.1.2 (unreleased) | **0.2.0** | 0.2.0 |`), and push it as a commit `chore(PROJ-12): row X.Y.Z+1 (unreleased) in the table of supported OFE versions`: the PR's dry run quotes that row and fails in "Release notes section" without it. With the GitHub App the PR's checks start on their own; without it, **close and reopen** the PR to start them. It leaves the README's `VERSION=` line at the released version.

**Rehearsal** before the first release (`v0.1.0-rc.1`) and after larger changes to the release setup (a new factory-pipelines version, a changed `release.json` or gate): tag `vX.Y.Z-rc.N` on a commit of `main` and approve. Same gates and files; the Central Portal validates the signed bundle and the component drops it, the GitHub Release `vX.Y.Z-rc.N` is a pre-release marked as a rehearsal and carries the notes section, and the next-snapshot change is only shown. The pre-release stays.

**When something fails after the approval** (EC-1, EC-7): fix the cause (e.g. a secret), then **"Re-run failed jobs"** in the same run while its artifacts live (7 days), and approve again. Each step recognises what is already published: a version on Central and an existing GitHub Release are skipped, a draft of the failed attempt is replaced, the notes job replaces its section. **Never "Re-run all jobs"** (the first job stops at "already published") and **never a new tag for the same version**. After the artifacts expired: the next patch version.

**Tags are never moved or deleted.** The tag ruleset "Release tags" (`refs/tags/v*`, restrict updates and deletions, no bypass) enforces it; the first job warns if it is missing or has a bypass. Fix forward with the next patch version.

**Dry runs:** every pull request that changes `release.yml`, `.factory/release.json`, `scripts/release/**`, `pom.xml`, `.mvn/**` or the plug-in manifest runs the whole build stage with a throwaway signing key, the service-path gate and the notes section, without the performance gate; a newer push cancels it. Actions → Release → "Run workflow" (dry run, optionally with a version) also runs the performance gate. Artifacts (14 days): `release-X.Y.Z-staging`, `-files`, `-dry-run-bundle`, `-notes-section`.

**Changing the component version:** a new factory-pipelines version changes the two `uses:` lines of `release.yml` and the `$schema` of `.factory/release.json` together (`release-config` checks that they agree and validates against that version); `scripts/release/prepare` follows `release.yml` by itself. Rehearse afterwards.
### Publishing to the OFC

Each release's definition documents (the four `AssertionDefinition` files attached to the GitHub Release; never the profile, the schema bundle, the codelists or the SBOM) are published to the OFF Catalogue (OFC) under their ids and digests, so that profiles pinning them are accepted and evaluators resolve them there. The workflow is `.github/workflows/ofc-publish.yml` ("Publish to the OFC"), the publisher `scripts/release/ofc_publish.py`; the OFC contract is that of the version pinned in `pom.xml` (`ofc.version`).

**Automatic, after a release:** the job "Publish to the OFC" of `release.yml` runs after the notes job of a release `vX.Y.Z` (never for a rehearsal or a dry run), in the environment `ofc`. Without the repository variable `OFC_BASE_URL` it ends successfully with a notice "No OFC is configured"; the release is complete. A failure of this job fails the release run but changes nothing the release published: catch up by hand.

**By hand, for any released version** (also to catch up after a failure, or for earlier releases once an OFC is configured): Actions → "Publish to the OFC" → "Run workflow" → "Use workflow from" → **Tags** → `vX.Y.Z`. The tag must have a GitHub Release (not a draft or pre-release) and contain this workflow (from the first release with PROJ-13 on). Started on a branch, a rehearsal tag, a tag without a GitHub Release, or without `OFC_BASE_URL`, the first job "Check the run" fails, saying why; nothing is sent.

**What a run does:** (1) downloads the release's `.json` files and `SHA256SUMS`, checks every definition against `SHA256SUMS` and its build provenance attestation (`gh attestation verify <file> --repo open-fitness-framework/off-checks-inspire-tn`); a missing file, a digest mismatch or a missing attestation fails the run, naming the file, and nothing is sent. (2) Looks up, without the token, which digests the OFC holds under each id (`GET v1/artifacts?id=…`): our digest = `held` (whoever published it), no refs = to publish, only other digests = `collision`. (3) Only if something is to publish: checks the token (`GET v1/publisher`), then sends each missing definition (`POST v1/definitions` with `Content-Digest`), in the order of their ids. Transient failures (no connection, a timeout, `429`, `5xx`) repeat (2) and (3) with growing waits, honouring `Retry-After`, for 10 minutes; permanent ones (`401`, `403`, `409`, `422`, another `4xx`, a redirect) stop at once and keep what was stored.

**Reading the summary:** the job summary of "Publish the definitions" has one row per definition with id, version, SHA-256 and outcome: `stored` (sent and stored now), `held` (the OFC already holds these bytes under the id; nothing sent), `collision` (the id holds other bytes) or `not sent`; then the result. A second run of the same version lists every definition as `held` and sends nothing. The log and summary never contain the token or a document's content.

**A collision** (the id holds other bytes in the OFC, e.g. another publisher's document): nothing of the set was sent and the run fails, naming every colliding id. Never change a released definition to get around it. Either the OFC operator resolves it (`ofc ownership reassign`, the OFC's runbook), or the definition needs a new version (a new id), published with the next release. Then run "Publish to the OFC" again on the tag.

**Other failures:** `token check (GET v1/publisher): 401` or "no publisher role": the token expired or lacks the role; renew it (below) and run again by hand. `gave up after … s`: the OFC was unreachable for the whole retry window; run again later. `422 INVALID_DEFINITION` with violation codes and pointers: the OFC's off-core reads the definition differently; open an issue (on the specification or off-core, as the violation says) and publish once it is resolved; what was stored before stays. `409 VERSION_TAKEN` after a look-up: another run stored the same id at the same time (EC-6); run again, the definition is then `held` or a `collision`. Definitions dropped from a later release are never withdrawn from the OFC.

**Renewing the token:** ask the operator of the OFC's gateway (the combined OFE + OFC + OVA deployment) for a new gateway token with the publisher role for the OFF project's publisher identity (the same `sub`: a new `sub` is a new publisher that owns nothing); Settings → Environments → `ofc` → `OFC_PUBLISHER_TOKEN` → update. Run "Publish to the OFC" on the latest release tag: it must list every definition as `held` without failing (it checks the token only when something is to send).

**New OFC release:** in a PR, raise `ofc.version` in `pom.xml`; replace `src/test/resources/ofc/openapi-<old>.yaml` by the new tag's `off-catalogue-server/src/main/resources/openapi/openapi.yaml` (verbatim, as `openapi-<new>.yaml`) and update `openapi.source.json` (version, source URL at the tag, SHA-256, date); `OfcPinTest` fails until both agree. Compare the new tag's `deploy/compose.test.yml` with `src/test/resources/ofc/compose.yml` (services, gateway and blob store settings) and follow its changes, except a digest on Chainguard's MinIO image: it stays `cgr.dev/chainguard/minio:latest-dev` without a digest, because Chainguard's free images serve only their newest build (a pinned digest stopped pulling on 2026-12-09). Run `./mvnw -B verify` (the stand-in is checked against the new contract; adapt `ofc_publish.py` and the stand-in if the contract changed) and let the CI job `Service path (Docker)` run `OfcPublishIT` against the new image. Note the version in `docs/stack.md` and `CHANGELOG.md`.

- **Vulnerability in a dependency:** merge the Dependabot PR (or upgrade by hand), then make a patch release.
- **Vulnerability in the plug-in:** handle it through a GitHub security advisory (private fork), make a patch release, publish the advisory.
- **Spec change (new draft):** open a tracking issue, write specs for the changes; definition documents get new versions when their meaning changes.

## 11. One-time steps (human)

- [ ] GitHub Actions allowed in the repo (Settings → Actions → General)
- [ ] Dependabot alerts and security updates on; private vulnerability reporting on (Settings → Code security)
- [ ] Branch protection on `main` through the organisation rulesets (Terraform), with the CI checks of PROJ-2 required once they exist
- [x] Before PROJ-12: GitHub environment `release` (required reviewer: you, tags `v*` only) with the secrets of section 6 (`GPG_PRIVATE_KEY` holds the signing subkey only)
- [x] Before PROJ-12: Settings → Actions → General → "Allow GitHub Actions to create and approve pull requests" (the release opens the next `-SNAPSHOT` PR)
- [x] Before PROJ-12: tag ruleset "Release tags" (Settings → Rules → Rulesets): target tags `refs/tags/v*`, "Restrict updates" and "Restrict deletions", no bypass
- [x] Optional (PROJ-12): the organisation's GitHub App for releases installed for this repository, with `RELEASE_APP_CLIENT_ID` and `RELEASE_APP_PRIVATE_KEY` as organisation or repository secrets (section 6); then the next-snapshot PR's checks start on their own
- [x] After PROJ-12 is merged: the rehearsal `v0.1.0-rc.1`, then the release `v0.1.0` (section 10, "Release"); both done on 2026-12-09
- [x] As soon as possible (it does not block a release, PROJ-12): confirm the reuse terms of the ISO 19139 schemas (ask OGC, which hosts them at `schemas.opengis.net/iso/19139/`) and of the INSPIRE registry codelists (ask the Publications Office, `op-copyright@publications.europa.eu`); record the answers in `NOTICE` and section 8. Recorded on 2026-12-09: the ISO 19139 schemas under ISO's own terms, as they are, without asking ISO; the codelists under CC BY 4.0
- [ ] Before the first publication to the OFC (PROJ-13; not needed to build or release): a deployed OFC reachable over HTTPS, its base URL as the repository variable `OFC_BASE_URL` (ending with `/`; Settings → Secrets and variables → Actions → Variables)
- [ ] Before the first publication to the OFC (PROJ-13): GitHub environment `ofc` (Settings → Environments), deployment branches and tags limited to tags `v*`, **no** required reviewer, with the secret `OFC_PUBLISHER_TOKEN` (section 6): a gateway token of that OFC with the publisher role, for the OFF project's publisher identity. Then run "Publish to the OFC" by hand on every earlier release tag that has the workflow (section 10, "Publishing to the OFC")
- [ ] Add `SECURITY.md` (supported versions, report through GitHub private vulnerability reporting)

## 12. Check by the factory

**Date:** 2026-12-07 · **Spec:** PROJ-1 (issue #1) · **Basis:** the factory's operations conventions (`conventions/README.md`) read together with the deviations in section 9.

**Result:** the decisions from `/init` hold. "Not deployed as a service" is consistent with briefing, PRD, stack and code; no requirement contradicts it or a recorded deviation, and no decision for the human was left open. The check closed documentation gaps only (listed below); no secret value was found in the repository. `./mvnw -B verify` and every check in `.factory/setup.json` (`format`, `build`, `workflows`) were green.

**State of the repository:** only the skeleton (Maven build with its quality gates, `InspireTnChecksInfo`, `package-info`, one unit test, `src/build/forbidden-apis.txt`). There was no check code yet, so state, dependencies and requirements were checked against the briefing, the PRD and `docs/stack.md`; each check feature (PROJ-3 to PROJ-8) keeps sections 3, 6 and 8 current in its own PR.

**Checked items:**

| Item | Result |
|---|---|
| State | none at runtime (section 3). Added: no temporary files outside the output directory and no caches across `execute` calls, and how a later feature records a change |
| External dependencies | Maven Central, GitHub and the OFC are build and release time only. Schema locations, codelist registry URIs and outside references in the data are never fetched at check time; added as a row in section 8. The fallback download script for third-party files is limited to build or installation time |
| Operational requirements | no network and no processes, trust model (PROJ-19), OFE version, limits, data protection, third-party terms, Maven Central rules, reproducible builds, supply chain, Java versions, quality gates and spec tracking are each mapped in section 8. Added: the limits run is held to the 2 CPU / 2 GiB budget (PROJ-10); data protection also covers exception messages and test output |
| Deviations | deployment, pipelines, `delivery.json`, platform specs, secrets and flags were recorded. Added explicit rows for state and backup, health, observability and watchdog, and the platform checks used in `.factory/setup.json` |
| Secrets | release secrets in the GitHub environment `release` (section 6), names only. Added: the organisation-managed `tf-*` workflows and the organisation secrets they use. No secret value, private key or token in the repository; the offline copy of the signing key is named by reference to off-core's `docs/operations.md` |
| `docs/stack.md` and `.factory/setup.json` | consistent: the stack names `format`, `build` and `workflows`, `setup.json` has exactly these; no change |
| Open human steps | section 11 unchanged; the ISO 19139 and codelist terms block PROJ-12, not the features before it |

## 13. Performance job (PROJ-10)

Proves the design target: the four checks in **one assessment** on 1 million road links (about 5 GB of GML) within the OFE's check timeout, held to 2 CPUs and 2 GiB, in two layouts on the same data: **in-process** (the engine harness in one container) and, since PROJ-15, the **runner layout** (one job through `ofe serve` and the check runner of `deploy/compose.yml`).

**Triggers.** By hand for any branch: Actions → *Performance* → *Run workflow* (`workflow_dispatch`; GitHub offers it once `performance.yml` is on `main`). Called by the release workflow of PROJ-12 (`uses: ./.github/workflows/performance.yml`) before anything is published. Not on pull requests or on a schedule at full size; the CI job "Service path (Docker)" runs both layouts at the small size on every pull request that is not documentation-only (below). Job timeout 90 minutes; permissions `contents: read`.

**What a run does** (`scripts/performance`, the one implementation for GitHub and local runs):
1. checks Docker (at least 2 CPUs and 3 GiB memory for Docker, 4 GiB with the runner layout) and whether the runner layout can run (Linux with Docker Compose v2.24 or later; skipped on Docker Desktop);
2. builds the plug-in JAR of the checked-out commit (`./mvnw package`) and a measuring image (`scripts/performance-image/Dockerfile`): the OFE's JRE base image at the same digest, the JAR, the engine harness with its libraries, the vendored artifacts and the statements; nothing is downloaded while measuring;
3. for the **valid dataset**, then the **defect variant**: checks the free disk (dataset plus 1 GiB, EC-1; with the runner layout twice the dataset plus 1 GiB, for the job's downloaded copy), generates the dataset into a Docker volume with `RoadDatasetGenerator` (seed 20261208), compares every file's SHA-256 with `src/test/resources/performance/datasets.json` (a difference stops the run and names the file), then runs the assessment in a container with `--cpus 2 --memory 2g --memory-swap 2g --network none` and the OFE's JVM options (`-XX:MaxRAMPercentage=75 -XX:+ExitOnOutOfMemoryError`, i.e. a 1.5 GiB heap). Then the same data in the runner layout (below). Generating a variant first empties the volume, and the runner layout's Compose project is removed with its volumes (the job's downloaded copy) before that, so only one variant is on disk at a time;
4. writes `summary.md` (also the job summary) and `results.json`, uploaded as the artifact `performance-results` (30 days).

**The assessment.** The four statements of `.github/workflows/performance-statements.json` (schema conformity with the TN Road bundle and both entry schemas; codelist conformance for `formOfWay`, `surfaceCategory`, `tn:direction` and `restriction`; reference resolution for `net:startNode`, `net:endNode` (target `tn-ro:RoadNode`) and `net:element`; link–node geometry with a tolerance of `"0.5"` m) run through the engine harness (`off-engine-core`, the packaged JAR from a plug-in directory) with the OFE's defaults: check timeout 10 minutes, parallelism = CPUs (two checks at a time). Each check reads the files itself.

**The runner layout (PROJ-15).** Per variant, after the in-process assessment:
- a helper container from the measuring image, on the host network, serves a test gateway's JWKS and the dataset over HTTPS (a CA generated at run time) on the host's loopback, straight from the dataset volume;
- `scripts/performance` starts **`deploy/compose.yml` as it is**, with `scripts/performance-image/compose.runner-layout.yml` laid over it for test values only (issuer, gateway, public and evidence base URL), the host network of `ofe`, the download allowlist and the test CA; the plug-in directory holds the run's JAR, `OFE_PLUGIN_ALLOWLIST` is its SHA-256, and the signing key is generated with the OFE image for the run. The runner's settings come from `deploy/compose.yml` and are read back from `docker compose config` for the summary: 2 CPUs, 2 GiB container, runner heap 512 MiB, `checkWorkerMaxHeap` 1 GiB, two statements at once (`OFE_CHECK_PARALLELISM`, in both services);
- the helper submits **one job** with the same four statements, the dataset named as a file list of https URLs (a manifest snapshot), polls it, fetches the report and its evidence, and judges the records with the same expectations as the in-process layout. It samples the runner container's cgroup (the host's cgroup tree mounted read-only) every 200 ms: the memory right before the job (the runner idle) and the peak during the job, without and with page cache, and the cgroup's OOM kills;
- the download time, the check worker's start time and each statement's run time are the OFE's own figures from its JSON log (`download.started`/`download.finished`, `runner.worker_started`, `check.finished`); the job's time runs from submission to the issued report (`createdAt` to `finishedAt` of the job);
- the services' logs are kept with the results; then `docker compose down --volumes`.

**Expected results.** Valid: `earl:passed`, `completed` with value `1`, `earl:passed`, `earl:passed`, no limitations. Defect variant (planted: 0.1 % of the 4 million bound codes wrong, 1,000 dangling node references, 1,000 link ends moved about 1 m, 100 schema errors): `earl:failed`, value exactly `0.999`, `earl:failed`, `earl:failed`; every count in the evidence equals the planted count, and listed groups and occurrences respect the default caps (100/100).

**Budgets and verdict.**

| Figure | Within budget | Marked "over budget" | Run fails |
|---|---|---|---|
| each check's wall time (the engine's own `durationMs`) | ≤ 5 min | > 5 and ≤ 10 min | `CHECK_TIMEOUT` (10 min) or `CHECK_FAILED` |
| peak memory of the container without page cache (sampled every 200 ms) | ≤ 1.6 GiB | > 1.6 GiB | container killed for memory (`OOMKilled`, exit 137) or the JVM out of memory |
| results | – | – | any outcome, value or count other than expected |
| runner layout: each statement's run time (the runner's `durationMs`) | ≤ 5 min | > 5 and ≤ 10 min | `CHECK_TIMEOUT` or `CHECK_FAILED` (a worker out of its heap included) |
| runner layout: the runner container's peak memory without page cache | ≤ 1.6 GiB | > 1.6 GiB | the runner container or a process in it killed for memory (Docker's `OOMKilled`, a restart, or an OOM kill in its cgroup) |
| runner layout: the job | – | – | the job fails (`RUNNER_FAILED`, a download problem such as `DOWNLOAD_TOO_LARGE`, `DOWNLOAD_TIMEOUT`, `BINDING_MISMATCH`) or does not finish |

A run passes only if **both layouts pass on both variants**; the runner layout runs on a variant even when the in-process layout failed on it, so the summary shows both.

Only each check's time is budgeted; the whole assessment takes longer because two checks share two CPUs (EC-2), and is reported. The memory with page cache is reported for reference: the kernel counts the cached GML in the container but reclaims it at will.

**Reading the summary.** Header: commit, runner (CPUs, memory), container limits, the layouts that ran (or one line why the runner layout was skipped), the OFE version of the runner layout, dataset size and seed, budgets; at a size other than `full` a line that times and memory are not judged. Per variant: files, size, objects, digest check and generation time; under *In-process layout* the assessment's wall time, parallelism, timeout and the heap the JVM saw, per check its wall time, budget mark and result, the peak memory with its mark and the limits seen inside the container, and for the defect variant a table of planted and reported counts; under *Runner layout* a table **side by side** with the in-process layout: the settings in effect, the download time, the check worker's start, the total time (assessment, or job from submission to issued report), each check's time with its mark and result, the runner's memory before the job, the peak memory with its mark and with page cache; for the defect variant the planted and reported counts of the job. *Why the run failed* lists every problem and names the layout and the variant (EC-3).

**Local run.** In a working copy with Docker (Docker Desktop on Windows and macOS included) and a JDK 21+. On Linux with Docker Compose both layouts run, with the same rules as on GitHub; on Docker Desktop the runner layout is skipped (it needs host networking for the loopback gateway and data server) and the summary says so in one line:

```
scripts/performance                    # the design target (full)
scripts/performance --size scaled      # 100,000 links, a few minutes
scripts/performance --size small       # 1,000 links, a smoke test
```

Minimum: Docker with at least **2 CPUs and 4 GiB memory** on Linux with the runner layout (the 2 GiB runner beside `ofe serve` and the helper), **3 GiB** on Docker Desktop (Settings → Resources; with less the script stops instead of producing misleading figures, EC-5), and free disk in Docker's storage of about **12 GB** for `full` with the runner layout (the dataset and the job's downloaded copy, 5.05 GB each, plus 1 GiB and the images; 7 GB without it) and **2.5 GB** for `scaled` (1.5 GB without it). The disk check before generating counts the downloaded copy and stops naming the free and the needed space (PROJ-15 EC-3). Results go to `target/performance/results/` (`--out` to change). The summary is marked as a local run with the machine's CPUs and memory; local timings are never the budget check, only a GitHub-hosted run is.

**Changing the generator** (EC-4): run `java -cp target/test-classes:<test class path> org.openfitnessframework.off.checks.inspire.tn.performance.PerformanceMain record <work dir>` (needs about 5 GB of free disk), and commit the rewritten `datasets.json` in the same PR; `DatasetDigestsTest` fails until then.

**Measured figures** (GitHub-hosted runner). The first full run on `main` after PROJ-14: **2026-12-08, commit `550ec74`** ([run 48131099480](https://github.com/open-fitness-framework/off-checks-inspire-tn/actions/runs/48131099480)). Setup: runner with 4 CPUs and 15.6 GiB; container with 2 CPUs and 2 GiB, JVM heap 1.5 GiB, parallelism 2. Dataset: 97 files, 5.05 GB, 1,000,000 road links, 5,850,001 objects. **Passed** on both variants with the expected results; every count of the defect variant equals the planted count.

| Check | Valid: wall time | Valid: result | Defect: wall time | Defect: result |
|---|---|---|---|---|
| XML schema conformity | 2 min 32 s | `earl:passed` | 2 min 35 s | `earl:failed` |
| Codelist conformance | 1 min 12 s | value 1 | 1 min 19 s | value 0.999 |
| Reference resolution | 2 min 16 s | `earl:passed` | 2 min 26 s | `earl:failed` |
| Link–node geometry | 1 min 28 s | `earl:passed` | 1 min 32 s | `earl:failed` |
| Whole assessment | 4 min 5 s | | 4 min 12 s | |
| Peak memory without page cache | 1.57 GiB (within 1.6 GiB) | | 1.61 GiB (marked over budget) | |

Every check is within the 5-minute budget on both variants. The peak memory is the container's, with the JVM allowed a 1.5 GiB heap: it shows that the design target fits the 2 GiB limit, not how small a heap would do. A smaller heap was measured only for the two resolution checks, each alone (PROJ-14's QA report, factory job with 4 CPUs):
- reference resolution passes with 0.4 GiB (and with 320 MiB);
- link–node geometry passes with 0.4 GiB and runs out of memory at 320 MiB;
- PROJ-14's worst-case reference statement (no `targetTypes`, every `inspireId` indexed) needs between 480 and 614 MiB.

**Runner layout:** the full run on the pull request that moved to OFE 0.3.0 (#64): **2026-12-10, commit `7f210d0`**, merged to `main` as `a7270d6` with the same content ([run 48502676144](https://github.com/open-fitness-framework/off-checks-inspire-tn/actions/runs/48502676144)). Setup: runner with 4 CPUs and 15.6 GiB; `deploy/compose.yml` as it is (runner container with 2 CPUs and 2 GiB, runner heap 512 MiB, `checkWorkerMaxHeap` 1 GiB, two statements at once in the runner), OFE 0.3.0, the dataset downloaded over HTTPS on loopback; beside it the in-process figures of the same run. **Passed** on both variants in both layouts with the expected results; every count of the defect variant equals the planted count in both layouts.

| Figure | Valid: in-process | Valid: runner layout | Defect: in-process | Defect: runner layout |
|---|---|---|---|---|
| Download (97 files, 5.05 GB) | – | 12.2 s | – | 12.0 s |
| Check worker start | – | 0.7 s | – | 0.7 s |
| XML schema conformity | 2 min 27 s | 2 min 53 s | 2 min 27 s | 2 min 51 s |
| Codelist conformance | 1 min 14 s | 1 min 34 s | 1 min 15 s | 1 min 34 s |
| Reference resolution | 2 min 19 s | 2 min 45 s | 2 min 25 s | 2 min 53 s |
| Link–node geometry | 1 min 29 s | 1 min 45 s | 1 min 31 s | 1 min 49 s |
| Total: assessment, or job from submission to issued report | 4 min 0 s | 4 min 52 s | 4 min 2 s | 4 min 54 s |
| Memory before the job (runner idle) | – | 0.09 GiB | – | 0.08 GiB |
| Peak memory without page cache | 1.57 GiB (within 1.6 GiB) | 1.02 GiB (within 1.6 GiB) | 1.61 GiB (marked over budget) | 1.06 GiB (within 1.6 GiB) |

Memory fits with room to spare: the runner container (runner process and the one check worker with its 1 GiB heap) peaks at about 1.1 GiB of its 2 GiB. Time: each check takes 1.18 to 1.27 times as long in the runner layout as in-process on the same runner, and every check is within budget on both variants. The in-process peak of 1.61 GiB on the defect variant is marked over budget by 0.01 GiB; it follows the 1.5 GiB heap allowed in-process, not what the checks need, and marks do not fail a run (runbook in section 10).

**Before OFE 0.3.0** the runner layout took about three times as long. The first full run on `main` after PROJ-15 (**2026-12-09, commit `8e7e833`**, [run 48243644893](https://github.com/open-fitness-framework/off-checks-inspire-tn/actions/runs/48243644893); OFE 0.2.0, the same setup with two statements at once in both services) measured, runner layout against in-process on the valid variant: XML schema conformity 5 min 33 s against 1 min 57 s, codelist conformance 2 min 43 s against 57.6 s, reference resolution 4 min 59 s against 1 min 50 s, link–node geometry 3 min 16 s against 1 min 11 s, and about 9 minutes per job; XML schema conformity was marked over budget on both variants and reference resolution on the defect variant. OFE 0.2.0 started its check workers with `-XX:TieredStopAtLevel=1`, so the optimizing JIT compiler never ran ([off-engine#98](https://github.com/open-fitness-framework/off-engine/issues/98)); OFE 0.3.0 runs them with full tiered compilation, still with `-XX:+UseSerialGC`, and the run above confirms the compiler as the cause. The factory's full run on the PROJ-15 branch ([run 48177078458](https://github.com/open-fitness-framework/off-checks-inspire-tn/actions/runs/48177078458)) had shown the same ratio on a faster runner.

The runner held the four statements for 4 min 39 s (valid) and 4 min 41 s (defect), from handover to result. The `ofe` service carries no limit of its own: its `checks.loaded` shows 4 statements at once (this runner's CPUs), while `runner.connected` shows the runner's 2 and 600 s. Since OFE 0.3.0 the job's deadline follows the runner's values, so it is 20 minutes (two rounds of the 10-minute check timeout) whatever the `ofe` service's CPUs ([off-engine#97](https://github.com/open-fitness-framework/off-engine/issues/97)). With OFE 0.2.0 that service would have set 10 minutes on this runner, which is why both services carried the limit until 0.3.0.

**Small size in CI (PROJ-15).** The CI job "Service path (Docker)" runs `scripts/performance --size small` (1,000 links, both variants, both layouts) on every pull request that is not documentation-only, and fails if a result rule fails in either layout; times and memory are not judged at this size, and its summary says so. Its results are uploaded as `performance-small` (14 days).

**Earlier shortfall (2026-12-08, issue #28, resolved by PROJ-14).** The first measurement in the factory job ran out of memory at a 1.5 GiB heap in reference resolution and link–node geometry. Their live heap reached 1.62 and 1.79 GiB, held in PROJ-4's shared object index. Schema conformity took 139 s with a heap peak of 0.45 GiB; codelist conformance took 64 s with 0.10 GiB. PROJ-14 (issue #35) replaced that index with a lean resolution index: references resolved in a second reading pass, ids and identifiers as fixed-size hashed keys. The run above is the first full run on `main` after it.
