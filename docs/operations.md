# Operations: off-checks-inspire-tn

> Created by `/init` on 2026-12-07. Basis: the Software Factory operations conventions (`conventions/README.md` in the factory repo).
> **off-checks-inspire-tn is a check plug-in and is not deployed as a service.** It reaches its users as a plug-in JAR with an artifacts archive on GitHub Releases and as a Maven artifact on Maven Central. It runs inside an OFE (CLI, or `ofe serve` with the check runner) that someone else operates. The service parts of the convention (environments, tiers, state, backup, health, observability, watchdog, flags) do not apply. Every deviation is listed under "Deviations" below with a reason.
> **Never put secret values here**, only their names.

## 1. Environments and placement

| Environment | Where | Trigger | Data |
|---|---|---|---|
| test | GitHub runner (CI only), Java 21 and 25 | every PR, push to `main` (PROJ-2) | synthetic TN Road fixtures in `src/test/resources/fixtures/`, the vendored artifacts in `artifacts/`, a generated performance dataset (scaled down) |
| performance | GitHub runner, manual workflow | before each release (PROJ-10) | the generated dataset at the design target (1 million links) |
| staging | – (none) | – | – |
| production | – (none). Releases go to **GitHub Releases** and **Maven Central** | release tag `v*` with approval on the GitHub environment `release` (PROJ-12) | – |

Server provisioning: none. No domain of its own.

## 2. Orchestration tier

- **Tier:** none (not deployed as a service).
- **Reason:** the plug-in is a JAR that operators put into the plug-in directory of their OFE, which brings its own operations (off-engine `docs/operations.md`).
- **Target tier later:** none.

No environment runs on the factory server, so no capacity calculation is needed.

## 3. State, backup and restore

**State:** none. The plug-in has no database, no volumes and no files of its own at runtime.

- At runtime the checks read the snapshot files and the pinned artifacts the OFE hands them and write evidence only into their output directory, which belongs to the OFE's job. Caches (compiled schema set, codelists, object index) live only inside one `execute` call.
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
- **Dependabot alerts and security updates:** vulnerable dependencies (for example JTS) appear as alerts and PRs; version update PRs come from `.github/dependabot.yml` (PROJ-2).
- **Security reports** through GitHub private vulnerability reporting (section 11).

## 6. Secrets

No Infisical project: no runtime and no hosts. The only secrets are for releasing, stored as **GitHub environment secrets** of the environment `release` (required reviewer: the maintainer, tags `v*` only), the same set as off-core and off-engine:

| Name | Environment | Purpose |
|---|---|---|
| `MAVEN_CENTRAL_USERNAME`, `MAVEN_CENTRAL_TOKEN` | `release` | Central Portal user token for publishing |
| `GPG_PRIVATE_KEY`, `GPG_PASSPHRASE` | `release` | signing the Maven artifacts with the OFF release signing subkey (subkey only) |

GitHub Release assets and attestations are published with the workflow's `GITHUB_TOKEN`. Publishing to the OFC (PROJ-13) will need a publisher credential; its name is decided in that spec.

Test fixtures contain no secrets; test keys for report verification are generated at test time and never committed as real keys.

## 7. Feature flags

- **OpenFeature + flagd:** not applicable. A plug-in has no runtime flags; a check that is not finished is not listed in the manifest or the service file.

## 8. Additional requirements

| Requirement | Decision |
|---|---|
| No network, no processes in checks (SPI rules, briefing §3.1) | forbidden-apis rules on the main classes (`src/build/forbidden-apis.txt`) and a test that runs the checks without network; XML parsers hardened (no DTDs, no external entities, no XInclude, no external schema loading) |
| Trust model (off-engine PROJ-19) | the JAR carries the plug-in manifest from the start, and a test keeps manifest, service file and classes consistent. The README states that in OFE releases without PROJ-19 the OFE process runs plug-in code next to the signing key, and that with PROJ-19 and the runner plug-in code runs only in the runner |
| OFE version | built against OFE 0.1.0 until the first OFE release with PROJ-19; PROJ-9 and PROJ-12 switch to that release; no release of the plug-in on 0.1.0 |
| Limits | design target 1 million road links (about 5 GB of GML, up to 100 files) per check within 10 minutes on 2 CPUs and 2 GiB runner memory; scaled-down run in CI, full run before each release (PROJ-10); measured figures in the README |
| Data protection (GDPR) | the plug-in stores nothing outside the job; evidence holds identifiers, positions, counts and measured numbers, never attribute values or element text |
| Third-party files | INSPIRE schemas (EU, CC BY 4.0 under Decision 2011/833/EU), OGC GML 3.2.1 (OGC Software License), W3C `xlink.xsd` (W3C Document License), ISO 19139 schemas and INSPIRE registry codelists vendored unmodified in `artifacts/`, with source, terms and retrieval date in `NOTICE`. The terms of the ISO 19139 schemas and of the codelists are not confirmed yet (section 11); if either is refused, that group is downloaded by a script and checked against its pinned digest instead of being vendored |
| Maven Central publishing rules (sources, javadoc, signatures, complete POM metadata) | POM metadata in `pom.xml` since `/init`; sources and javadoc JARs, signing and the Central Portal bundle come with PROJ-12, following off-core's and off-engine's release setup |
| Reproducible builds | `project.build.outputTimestamp` in `pom.xml` since `/init`; the shaded JAR is reproducible (PROJ-3) |
| Supply chain | Dependabot for Maven and Actions (PROJ-2); actions pinned to commit SHAs; one bundled runtime library (JTS), shaded and relocated; `CODEOWNERS` requires owner review for `.github/`, `.factory/`, `.mvn/`, `pom.xml`, `artifacts/` and the plug-in manifest |
| Java versions | minimum Java 21 (`maven.compiler.release`, enforcer), tested on 21 and 25 in CI (PROJ-2) |
| Quality gates | `./mvnw -B verify`: Spotless, Error Prone + NullAway, `-Xlint:all -Werror`, tests, JaCoCo (≥ 90 % line, ≥ 85 % branch), javadoc with doclint, forbidden-apis, enforcer. The same checks run in `factory-verify` (`.factory/setup.json`) and in CI (PROJ-2) |
| Spec tracking | tracks OFF `0.3-draft` like off-core and off-engine; ambiguities go as issues to `open-fitness-framework/off-specification`, SPI gaps to `open-fitness-framework/off-engine` |
| Availability target, retention, data location | none: no service, no data |

## 9. Deviations from the convention

| What | Instead of the convention | Reason | Date |
|---|---|---|---|
| Deployment | no staging and production, no tier, no hosts | a check plug-in runs inside an OFE operated by someone else | 2026-12-07 |
| Pipelines | project-owned `.github/workflows/ci.yml` (PROJ-2) and `release.yml` (PROJ-12) instead of the `factory-pipelines` caller workflow `delivery.yml` | `factory-pipelines` v0.3.2 always builds a container image and starts a test environment, which does not fit a plug-in JAR | 2026-12-07 |
| `.factory/delivery.json` | not created; platform check `delivery-config` not used | no delivery pipeline, so no configuration for it | 2026-12-07 |
| Platform specs | only PROJ-1 (conventions check) and PROJ-2 (CI, adapted to Maven); PROJ-3 to PROJ-7 of the platform templates not generated | no health endpoints, deploys, state or runtime to observe | 2026-12-07 |
| Secrets | GitHub environment secrets (`release`) instead of Infisical | only release credentials, used by one workflow; no hosts | 2026-12-07 |
| Feature flags | not applicable | no runtime | 2026-12-07 |

## 10. Runbooks

- **CI red on `main`:** read the failing check in the Actions summary and fix it in a PR. Nothing is deployed, so there is nothing to roll back.
- **Check red with `HTTP Status: 429` from `repo.maven.apache.org`:** Maven Central rate-limited the runner; re-run the failed job. Maven retries such requests (`.mvn/maven.config`).
- **PR behind `main`:** the `main` ruleset allows only rebase merges. Update a PR branch with rebase (`gh pr update-branch <n> --rebase`, or "Update with rebase" in the web UI), never with a merge commit. On a factory branch do this only while the factory is not working on it.
- **New OFE release:** in a PR, raise the OFE version property in `pom.xml` (SPI, core and the `ofe` JAR together), run `./mvnw -B verify` and the end-to-end tests, and note the supported OFE versions in the README and `CHANGELOG.md`.
- **New INSPIRE schema or codelist version:** a new pinned artifact with its own `ArtifactRef` next to the old one, a `NOTICE` entry with the retrieval date, the example profile updated in the same PR; old artifacts stay as long as released profiles refer to them.
- **Release (PROJ-12):** tag `v*` → approval on the GitHub environment `release` → Maven Central bundle, GitHub Release with the plug-in JAR, the artifacts archive, `SHA256SUMS` and attestations. Details come with PROJ-12.
- **Bad release:** Maven Central artifacts cannot be deleted. Publish a fixed patch release and mark the bad version in the release notes and the README.
- **Vulnerability in a dependency:** merge the Dependabot PR (or upgrade by hand), then make a patch release.
- **Vulnerability in the plug-in:** handle it through a GitHub security advisory (private fork), make a patch release, publish the advisory.
- **Spec change (new draft):** open a tracking issue, write specs for the changes; definition documents get new versions when their meaning changes.

## 11. One-time steps (human)

- [ ] GitHub Actions allowed in the repo (Settings → Actions → General)
- [ ] Dependabot alerts and security updates on; private vulnerability reporting on (Settings → Code security)
- [ ] Branch protection on `main` through the organisation rulesets (Terraform), with the CI checks of PROJ-2 required once they exist
- [ ] Before PROJ-12: GitHub environment `release` (required reviewer: you, tags `v*` only) with the secrets of section 6 (`GPG_PRIVATE_KEY` holds the signing subkey only)
- [ ] Before PROJ-12: Settings → Actions → General → "Allow GitHub Actions to create and approve pull requests" (the release opens the next `-SNAPSHOT` PR)
- [ ] Before PROJ-12: confirm the reuse terms of the ISO 19139 schemas (ask OGC, which hosts them at `schemas.opengis.net/iso/19139/`) and of the INSPIRE registry codelists (ask the Publications Office, `op-copyright@publications.europa.eu`); record the answers in `NOTICE` and section 8
- [ ] Add `SECURITY.md` (supported versions, report through GitHub private vulnerability reporting)
