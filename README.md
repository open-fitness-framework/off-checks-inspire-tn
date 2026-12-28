# off-checks-inspire-tn

Check plug-in for the [OFF Engine](https://github.com/open-fitness-framework/off-engine) (OFE) that assesses INSPIRE Transport Networks Road datasets in GML 3.2.1, and the reference template for writing your own OFE check plug-ins. Part of the [Open Fitness Framework](https://github.com/open-fitness-framework/off-specification) (OFF, tracking `0.3-draft`).

This README is the guide for three readers:
- **profile authors** who use the checks in a fitness profile: sections [1](#1-what-the-plug-in-checks-and-what-it-does-not-say) and [2](#2-using-the-checks-in-a-profile);
- **operators** who install the plug-in into an OFE: sections [7](#7-installing-in-an-ofe), [8](#8-trust) and [9](#9-measured-limits);
- **plug-in authors** who start their own plug-in from this repository: sections [3](#3-layout-of-the-repository) to [6](#6-tests) and [10](#10-replacing-the-checks-with-your-own).

The commands are POSIX shell. On Windows, run them in WSL or Git Bash, and build with `mvnw.cmd` instead of `./mvnw`. Vision and scope: [docs/PRD.md](docs/PRD.md); feature map: [features/INDEX.md](features/INDEX.md); changes: [CHANGELOG.md](CHANGELOG.md). Licensed under the [Apache License 2.0](LICENSE); vendored third-party files keep their own terms (section [11](#11-third-party-files-and-their-terms)).

## 1. What the plug-in checks and what it does not say

The plug-in adds four checks to an OFE. Each implements one OFF assertion definition:

- **XML schema conformity** (test): every file of a snapshot validates against a pinned XML Schema bundle, starting from the entry schemas the profile names (for TN Road: `RoadTransportNetwork.xsd` 4.0 and WFS 2.0).
- **Codelist conformance** (measurement): the share of coded values (`xlink:href` of the bound properties) that are values of pinned codelist snapshots, such as LinkDirectionValue or FormOfWayValue.
- **XML reference resolution** (test): the listed reference properties (for example `net:startNode`, `net:endNode`, `net:element`) resolve to an object of the allowed types inside the snapshot, across files.
- **Link–node geometry** (test): the start and end of every link lie within a tolerance in metres of the nodes the link names (geodesic for ETRS89 and WGS 84, planar for projected CRSs).

The plug-in **produces evidence and never decides fitness**. Tests report EARL outcomes (`earl:passed`, `earl:failed`, `earl:inapplicable`, `earl:cantTell`), the measurement reports a value with its numerator and denominator, and each check writes one JSON evidence file with grouped, masked findings (never attribute values or element text). Whether a dataset is fit for a purpose is decided by whoever evaluates the signed report against a fitness profile, for example with [off-core](https://github.com/open-fitness-framework/off-core).

What the reports do **not** say:
- **No statement of INSPIRE compliance.** The checks cover parts of the INSPIRE TN abstract test suite (each requirement of the example profile names the ATS test case it corresponds to); passing them is not conformity with the INSPIRE implementing rules or technical guidelines.
- **No other TN subthemes.** The pinned schema bundle, codelists and example profile are for TN Road only; rail, water, air and cable transport are not covered (the three generic definitions could assess them with other pinned artifacts).
- **Nothing fetched at check time.** Only the pinned artifacts count. Schema locations, codelist registry URIs and references outside the snapshot are never resolved over the network; references outside the snapshot are counted and reported, not followed.

## 2. Using the checks in a profile

A profile names a definition by its `ArtifactRef` (id and SHA-256 digest) and passes the parameters the definition's `parameterSchema` allows. The four definitions:

| Definition id | Version | Kind | What it assesses | Parameters |
|---|---|---|---|---|
| `https://open-fitness-framework.org/defs/xml-schema-conformity/1.0` | 1.0 | test | Whether every XML file of the snapshot is valid against a pinned set of XML Schema 1.0 schemas. | `schema` (ArtifactRef of the schema bundle ZIP), `entrySchemas` (URLs) |
| `https://open-fitness-framework.org/defs/codelist-conformance/1.0` | 1.0 | measurement | The share of coded values of the bound properties that are values of their pinned codelist snapshots. | `bindings`: per binding `property`, optional `featureTypes`, `codelist` (ArtifactRef), optional `extensionValues` and `voidValues` (`valid`, `invalid` or `excluded`) |
| `https://open-fitness-framework.org/defs/xml-reference-resolution/1.0` | 1.0 | test | Whether the listed reference properties resolve to an object of the allowed target types in the snapshot. | `properties` (each with optional `targetTypes`), optional `fragmentScope`, `internalUriPrefixes`, `identifierRules` |
| `https://open-fitness-framework.org/defs/inspire-tn/link-node-geometry/1.0` | 1.0 | test | Whether every link starts and ends at its start and end node within a tolerance in metres. | `linkTypes`, `nodeTypes`, `tolerance` (decimal string and unit), optional `projectedCrs`, `fragmentScope`, `internalUriPrefixes`, `identifierRules` |

Each definition's full text, including what counts as not assessable and the evidence format, is its `interpretation`, in [`src/main/resources/definitions/`](src/main/resources/definitions/).

**Where the digests come from.** This README contains no digest, so it cannot go stale. Take each definition's digest from the plug-in manifest in the JAR ([`src/main/resources/META-INF/ofe/plugin-manifest.json`](src/main/resources/META-INF/ofe/plugin-manifest.json) in this repository), or from the OFE that will run the checks:

```sh
ofe checks list --plugin-dir /path/to/plugins --json
```

`ofe checks list --json` lists every check with the id and digest of each definition it implements. An OFE refuses a statement whose definition digest it does not know.

**Where to get the definitions.** Every release attaches its four definition documents to its GitHub Release `vX.Y.Z`, with `SHA256SUMS` and a build provenance attestation for each (section [7](#7-installing-in-an-ofe)). Once an OFF Catalogue (OFC) is configured for this project, each release's definitions are also published to that OFC under their ids and digests, so that the OFC accepts a profile that pins them and evaluators and readers of reports resolve them there, without the plug-in. The OFC never changes a stored version, and a definition dropped from a later release stays there. Profiles, the schema bundle and the codelists are not published to that OFC.

**Pinned artifacts.** The checks read only artifacts the OFE hands them by `ArtifactRef`, never anything from the network. [`artifacts/artifacts.json`](artifacts/artifacts.json) lists them in the OFE's index format (id, digest, path), and the OFE resolves them from its artifact directory (`--artifact-dir`, `OFE_ARTIFACT_DIRS`):
- the TN Road 4.0 schema bundle `inspire-tn-ro-4.0-schemas-2026-12-07.zip` (the INSPIRE, GML, WFS, ISO 19139 and W3C schemas it imports, each at the path of its URL);
- eleven INSPIRE registry codelist snapshots `inspire-codelist-<Name>-2026-12-08.en.json` (the registry's own English JSON export);
- the example profile `profiles/inspire-tn-road-routing-1.json`.

A profile names an artifact in a parameter exactly as listed there, for example `"schema": {"id": "https://open-fitness-framework.org/artifacts/inspire-tn-ro-4.0-schemas/2026-12-07", "digest": {"algorithm": "sha-256", "value": "…"}}`, with the digest copied from `artifacts/artifacts.json`. A new schema or codelist version becomes a new artifact with its own id; old ones stay as long as profiles refer to them.

**The example profile.** [`artifacts/profiles/inspire-tn-road-routing-1.json`](artifacts/profiles/inspire-tn-road-routing-1.json) (id `https://open-fitness-framework.org/profiles/inspire-tn-road-routing/1`) is for routing on a national road network. Its five requirements, and the end-to-end fixture in [`src/test/resources/fixtures/e2e/`](src/test/resources/fixtures/e2e/) that breaks each one:

| Requirement | What it requires | Fixture that breaks it |
|---|---|---|
| `schema-valid` | Every file validates against the pinned TN Road 4.0 bundle with the entry schemas `RoadTransportNetwork.xsd` and `wfs.xsd`. | `schema-error` (one element in the wrong order) |
| `routing-codes` | Every traffic flow direction is a LinkDirectionValue and every access restriction an AccessRestrictionValue, without exception (value 1). | `wrong-direction-code` |
| `descriptive-codes` | At least 99 % of the form of way, form of road node and road surface category values are values of their codelists. | `unknown-form-of-way` |
| `references` | Every start and end node of a link resolves to a road node, and every network element to a road link or road node, anywhere in the snapshot. | `dangling-node` |
| `link-node-geometry` | The start and end of every road link lie within 1 cm of the road nodes it names. | `node-beyond` (a node 11 mm away) |

The fixtures `valid`, `node-within` (a node 9 mm away) and `split` (the same network in three files) meet all five requirements.

## 3. Layout of the repository

```
pom.xml                         build, versions, quality gates, shading
src/main/java/                  the checks (base package org.openfitnessframework.off.checks.inspire.tn)
src/main/java-templates/        InspireTnChecksInfo, generated with the version from pom.xml
src/main/resources/             plug-in manifest, service file, definition documents
src/build/forbidden-apis.txt    no network, no processes in the main code
src/build/released-definitions.json   the definitions that a release preparation recorded (never change)
src/test/java/                  unit, integration and end-to-end tests, test support
src/test/resources/fixtures/    synthetic TN Road datasets, each changing exactly one thing
src/test/sample/                the sample plug-in of the tests, built into a JAR at test time
artifacts/                      pinned artifacts with artifacts.json: schema bundle, codelists, example profile
deploy/                         operator Compose example, derived image, Compose file of the service path test
scripts/                        retrieval of the vendored artifacts, the performance run, the release and the publication to the OFC (scripts/release)
docs/                           PRD, stack, design system (definitions, evidence), operations
features/                       one folder per feature: spec, design, QA report
.github/                        CI, performance, release and "Publish to the OFC" workflows and their scripts
.factory/release.json           what the release publishes (the release component of factory-pipelines)
NOTICE                          sources and terms of the vendored third-party files
```

The main packages below `org.openfitnessframework.off.checks.inspire.tn`:

| Package | Content | Reusable? |
|---|---|---|
| `tn.gml` | hardened streaming GML reading: snapshot files with one outcome each, fixed limits, reading problems, the lean resolution index, references and void properties, geometry end points | **generic**: reusable for any GML-based check |
| `tn.evidence` | evidence building blocks: grouped findings with caps, masked messages, path namespaces, check configuration, JSON output | **generic**: reusable for any check with grouped findings |
| `tn.resolution` | reference resolution rules shared by the reference and topology checks | specific to these checks |
| `tn.schema` | XML schema conformity | specific |
| `tn.codelist` | codelist conformance | specific |
| `tn.reference` | XML reference resolution | specific |
| `tn.topology` | link–node geometry | specific |

Each check package has its public `Check` class at its root and the implementation in `.internal`.

## 4. Build

```sh
./mvnw -B verify
```

builds the plug-in and runs every quality gate; it must be green for every change:
- formatting: Spotless with google-java-format and sortPom (`./mvnw spotless:apply` fixes it);
- Error Prone with NullAway (JSpecify mode) and `-Xlint:all -Werror`;
- forbidden-apis on the main code: no `java.net`, sockets, HTTP clients or process APIs ([`src/build/forbidden-apis.txt`](src/build/forbidden-apis.txt));
- unit and integration tests, including the end-to-end CLI path with the released `ofe` JAR (section [6](#6-tests));
- JaCoCo coverage of at least 90 % of lines and 85 % of branches;
- Javadoc with doclint;
- the enforcer rules: Java 21 or later, Maven 3.9 or later, dependency convergence, only released OFF artifacts.

The result is **one shaded JAR**, `target/off-checks-inspire-tn-<version>.jar`: the plug-in's classes, the definition documents, the plug-in manifest, the service file, `META-INF/LICENSE` and `META-INF/NOTICE`. A bundled library (none today) is relocated under `org.openfitnessframework.off.checks.inspire.tn.shaded`, so it cannot clash with the OFE's own libraries or another plug-in's. `off-engine-spi` and `off-core` are in `provided` scope: the OFE supplies them at runtime and they are never bundled.

The JAR is **reproducible**: `project.build.outputTimestamp` fixes every timestamp, so the same commit gives a JAR with the same SHA-256. [`.github/scripts/check-reproducible`](.github/scripts/check-reproducible) builds twice and compares; CI runs it on Java 21 and 25.

## 5. Manifest and digests

The OFE learns what a plug-in offers without running its code, from two files in the JAR:
- **The plug-in manifest** [`src/main/resources/META-INF/ofe/plugin-manifest.json`](src/main/resources/META-INF/ofe/plugin-manifest.json), format v1 (`https://open-fitness-framework.org/ofe/plugin-manifest/v1`, off-engine PROJ-19; `ofe plugin-manifest` prints its schema): the checks sorted by id, each with its version (the plug-in version) and its definitions (`ArtifactRef`, the path of the definition document in the JAR, whether it has a `DefinitionPlugin`). The version is written only in `pom.xml`: the build puts it into the manifest (`${project.version}`, the only filtered resource) and into `InspireTnChecksInfo`, which the checks return.
- **The service file** [`src/main/resources/META-INF/services/org.openfitnessframework.off.engine.spi.Check`](src/main/resources/META-INF/services/org.openfitnessframework.off.engine.spi.Check): the same checks, one class per line, sorted.

The manifest consistency test (`ManifestConsistency`, run by `ManifestConsistencyTest` on broken samples and by `PluginJarIT` on the real JAR) keeps manifest, service file and classes in agreement: every class in the service file is in the manifest and the other way round, ids, versions and definitions are equal, every definition document is at its path with exactly the digest the manifest states. The OFE does the same: `ofe checks list --verify` loads the classes and compares, and the check runner stops with `PLUGIN_MANIFEST_MISMATCH` if they differ.

**Definition pins.** `PinnedDefinitions` lists the `ArtifactRef` of every definition the plug-in ships; `DefinitionPinsTest` fails as soon as a definition document's bytes change. A profile pins a definition by its digest and every report names it, so a definition's bytes never change once released: other bytes would make existing profiles and reports refer to a document that no longer exists. Any change of meaning, parameters or evidence format is a new definition version with a new id, next to the old one. From the first release on, [`src/build/released-definitions.json`](src/build/released-definitions.json) records every released definition (id, version, digest), and `ReleasedDefinitionsIT` fails the build if the JAR has other bytes under a recorded id and version; the record grows only through `scripts/release/prepare`.

## 6. Tests

| Kind | What it proves | How to run it |
|---|---|---|
| Unit tests (`*Test`, surefire) | the checks' logic, GML reading, evidence, messages, fixtures, the plug-in test support with broken samples, this README's links and names | `./mvnw -B test`; one class: `./mvnw -B test -Dtest=CodelistConformanceCheckTest` |
| Integration tests through `off-engine-core` (`*IT` in `…tn.plugin`, failsafe) | the packaged JAR loaded from a plug-in directory by the OFE's registry and run in a full, signed `assess` by the engine harness (`EngineHarness`); JAR content rules, manifest consistency, definition pins | `./mvnw -B verify`; one class: `./mvnw -B verify -Dtest=NONE -Dsurefire.failIfNoSpecifiedTests=false -Dit.test=CodelistConformanceIT` |
| End-to-end with the released `ofe` JAR (`CliPathIT`, `ReadmeCommandsIT`) | `ofe checks list`, `--verify` and `ofe assess` of the eight fixtures with the example profile, reports verified and evaluated with off-core; the runnable commands of section [7](#7-installing-in-an-ofe) run as written | in every `./mvnw -B verify` (the build downloads the `ofe` JAR of the pinned OFE version to `target/ofe/ofe.jar`) |
| Service path in CI (`ServicePathIT`, `ComposeExampleIT`) | `ofe serve` with the check runner, from the derived image and from [`deploy/compose.yml`](deploy/compose.yml), gives the same records as the CLI; a wrong allowlist entry stops it | needs Docker: CI job `Service path (Docker)`; locally `./mvnw -B verify -Dofe.e2e.service=true -Dtest=NONE -Dsurefire.failIfNoSpecifiedTests=false -Dit.test='ServicePathIT,ComposeExampleIT'` |
| Publication to the OFC (`OfcPublishTest`, `OfcPinTest`, Python tests of `scripts/release`) | the release's definitions are checked against `SHA256SUMS`, looked up first, never sent on a collision and uploaded only when missing; retries and refusals, against a stand-in OFC whose answers are checked against the pinned OFC version's `openapi.yaml` | in every `./mvnw -B verify`; the Python tests: `python3 -m unittest discover -s scripts/release/tests -t scripts/release/tests` |
| Publication to the real OFC in CI (`OfcPublishIT`) | the same against the pinned OFC image with PostgreSQL and MinIO: empty, second run, partly filled, collision, token without the publisher role; stored definitions download byte-identical | needs Docker: CI job `Service path (Docker)`; locally `./mvnw -B verify -Dofe.e2e.service=true -Dtest=NONE -Dsurefire.failIfNoSpecifiedTests=false -Dit.test=OfcPublishIT` |
| Scaled budget tests (`PerformanceScaledIT`, `ResolutionBudgetTest`, `SchemaBudgetTest`, `CodelistBudgetTest`) | time and memory at 100,000 links stay within the budgets that scale to the design target | in every `./mvnw -B verify` |
| Performance job | the design target: 1 million links in one assessment on 2 CPUs and 2 GiB | Actions → *Performance* → *Run workflow*, or locally `scripts/performance` (Docker; details in [docs/operations.md](docs/operations.md#13-performance-job-proj-10)) |

## 7. Installing in an OFE

**Minimum OFE version: 0.3.0**: with the check runner, the first OFE release that gives every statement its full check timeout however the containers are sized, and whose check workers run with the optimizing JIT compiler ([off-engine #97](https://github.com/open-fitness-framework/off-engine/issues/97), [#98](https://github.com/open-fitness-framework/off-engine/issues/98)); the plug-in manifest (off-engine PROJ-19), check workers (PROJ-20) and the plug-in allowlist (PROJ-21) came with 0.2.0. Tested with 0.3.0. For OFE 0.2.x use plug-in 0.1.0; OFE 0.1.0 is not supported ([CHANGELOG.md](CHANGELOG.md#supported-ofe-versions)). The OFE takes the plug-in JAR in its **plug-in directory** and the pinned artifacts (schema bundle, codelists and the example profile, listed in `artifacts.json`) as its **artifact directory**.

### Download a release

Each [GitHub Release](https://github.com/open-fitness-framework/off-checks-inspire-tn/releases) has the plug-in JAR, the artifacts archive (a ready artifact directory with `NOTICE` and `LICENSE`), the four definition documents, the SBOM, the pack descriptor `off-deploy-pack.json` and `SHA256SUMS`; its notes list the definitions and pinned artifacts with their digests and the release's measured figures.

```sh
VERSION=0.1.0
BASE="https://github.com/open-fitness-framework/off-checks-inspire-tn/releases/download/v$VERSION"
curl -fLO "$BASE/off-checks-inspire-tn-$VERSION.jar"
curl -fLO "$BASE/off-checks-inspire-tn-artifacts-$VERSION.tar.gz"
curl -fLO "$BASE/SHA256SUMS"
sha256sum --check --ignore-missing SHA256SUMS
mkdir -p plugins && mv "off-checks-inspire-tn-$VERSION.jar" plugins/
tar -xzf "off-checks-inspire-tn-artifacts-$VERSION.tar.gz"
grep " off-checks-inspire-tn-$VERSION.jar\$" SHA256SUMS | sed 's/^\([0-9a-f]*\) .*/sha-256:\1/' > plugin-allowlist
```

`plugins/` is the plug-in directory, `off-checks-inspire-tn-artifacts-$VERSION/` the artifact directory, and `plugin-allowlist` holds the JAR's **allowlist entry** (`sha-256:<SHA-256 of the JAR>`, the same value `ofe checks list` shows). In the commands below, use them in place of `target/local/plugins`, `artifacts` and `target/local/plugin-allowlist`.

**Verify a download.** `sha256sum --check` (above) compares the files with `SHA256SUMS`. Every file of the release has a build provenance attestation, which proves it was built by this repository's release workflow from the tagged commit. The shared release workflow in `thorsten-reitz/factory-pipelines` signs every file except `SHA256SUMS`, which this repository's own workflow signs, so only the other files need `--signer-repo`:

```sh
gh attestation verify "plugins/off-checks-inspire-tn-$VERSION.jar" --repo open-fitness-framework/off-checks-inspire-tn --signer-repo thorsten-reitz/factory-pipelines
gh attestation verify "off-checks-inspire-tn-artifacts-$VERSION.tar.gz" --repo open-fitness-framework/off-checks-inspire-tn --signer-repo thorsten-reitz/factory-pipelines
gh attestation verify SHA256SUMS --repo open-fitness-framework/off-checks-inspire-tn
```

The JAR on Maven Central has the same bytes and a GPG signature by the signing subkey of the OFF release key ("Open Fitness Framework release signing", primary key fingerprint `73FF 89DD 9C8A 54E2 897E  9DC3 71DC B092 6F01 622E`, published on `keys.openpgp.org` and `keyserver.ubuntu.com`); `gpg` shows that fingerprint as the signer:

```sh
CENTRAL="https://repo.maven.apache.org/maven2/org/open-fitness-framework/off-checks-inspire-tn/$VERSION"
curl -fLO "$CENTRAL/off-checks-inspire-tn-$VERSION.jar.asc"
gpg --keyserver hkps://keys.openpgp.org --auto-key-retrieve --verify "off-checks-inspire-tn-$VERSION.jar.asc" "plugins/off-checks-inspire-tn-$VERSION.jar"
```

**With off-deploy.** From release 0.1.1 on, a stack run with [off-deploy](https://github.com/open-fitness-framework/off-deploy) installs the plug-in with `off-deploy pack install off-checks-inspire-tn@<version>`: it checks the release, brings the JAR and the artifacts to the OFE, and publishes the four definitions and the example profile to the stack's own OFC. What it installs is listed in the release's `off-deploy-pack.json`.

**Maven coordinates** (plug-in authors and tool builders): `org.open-fitness-framework:off-checks-inspire-tn:$VERSION` on Maven Central, with sources, javadoc and a CycloneDX SBOM (classifier `cyclonedx`), every file signed. The plug-in needs Java 21 or later; `off-engine-spi` and `off-core` are `provided` dependencies, supplied by the OFE.

### Building it yourself

```sh
./mvnw -B package -DskipTests
```

This writes the plug-in JAR to `target/` and needs nothing else; this repository's [`artifacts/`](artifacts/) is the artifact directory. Built from a release tag with Java 21, as the release builds it, the JAR has the same SHA-256 as the released one (reproducible, section [4](#4-build)).

### The CLI

The commands call the OFE CLI as `ofe`. Get the runnable JAR of OFE 0.3.0 from [off-engine's release](https://github.com/open-fitness-framework/off-engine/releases/tag/v0.3.0) (`ofe-0.3.0.jar`; the build above also copies it to `target/ofe/ofe.jar`) and put a small script on your `PATH`, for example:

```sh
printf '#!/bin/sh\nexec java -jar "$HOME/ofe/ofe-0.3.0.jar" "$@"\n' > ~/.local/bin/ofe
chmod +x ~/.local/bin/ofe
```

Run the following from the root of your working copy; everything they write goes to `target/local/`. Put the JAR into a plug-in directory and list what the OFE sees, without running plug-in code:

<!-- readme-test: run -->
```sh
mkdir -p target/local/plugins
cp target/off-checks-inspire-tn-*.jar target/local/plugins/
ofe checks list --plugin-dir target/local/plugins
```

The last line shows the JAR with its **allowlist entry** `sha-256:<SHA-256 of the JAR>`. Keep it: the allowlist makes the OFE accept exactly this build and nothing else. (`sha256sum`, or `shasum -a 256` on macOS, gives the same value.)

<!-- readme-test: run -->
```sh
ofe checks list --plugin-dir target/local/plugins | grep -o 'sha-256:[0-9a-f]\{64\}' | tail -n 1 > target/local/plugin-allowlist
cat target/local/plugin-allowlist
```

Check that the classes match the manifest (this loads the plug-in's classes, see section [8](#8-trust)):

<!-- readme-test: run -->
```sh
ofe checks list --verify --plugin-dir target/local/plugins --plugin-allow "$(cat target/local/plugin-allowlist)"
```

A JAR built from another commit has another SHA-256. The OFE then stops before it opens the JAR, exits with 2 and names the file with `PLUGIN_NOT_ALLOWED`; take the new entry from `ofe checks list` after reviewing the new build:

<!-- readme-test: run, exit 2 -->
```sh
ofe checks list --verify --plugin-dir target/local/plugins --plugin-allow sha-256:0000000000000000000000000000000000000000000000000000000000000000
```

Generate the issuer's signing key and export its public key as a JWKS (consumers verify reports with it). For anything beyond a trial, keep the key outside the working copy, with mode 0600:

<!-- readme-test: run -->
```sh
mkdir -p target/local/keys
ofe keys generate --issuer https://ofe.example.org/issuer --out target/local/keys/signing-key.jwk
ofe keys export-jwks --issuer https://ofe.example.org/issuer --signing-key target/local/keys/signing-key.jwk --out target/local/jwks.json
```

Assess the `valid` fixture with the example profile. `ofe assess` exits 0 when it has issued a report, whatever the outcomes, and writes the signed report (a JWS):

<!-- readme-test: run -->
```sh
ofe assess \
  --issuer https://ofe.example.org/issuer \
  --signing-key target/local/keys/signing-key.jwk \
  --plugin-dir target/local/plugins \
  --plugin-allow "$(cat target/local/plugin-allowlist)" \
  --artifact-dir artifacts \
  --profile-file artifacts/profiles/inspire-tn-road-routing-1.json \
  --data src/test/resources/fixtures/e2e/valid/road-network.gml \
  --asset-id https://data.example.org/tn/road-network \
  --representation-id https://data.example.org/tn/road-network/gml \
  --snapshot-id https://data.example.org/tn/road-network/snapshots/valid \
  --out target/local/valid.report.jws
```

The report has one record per requirement of the profile. Verify and evaluate it with off-core and the JWKS; replace `valid` with another fixture of [section 2](#2-using-the-checks-in-a-profile) to see the requirement it breaks. On the CLI the plug-in runs in the process that holds the signing key, and the OFE says so with the warning `checks.plugins_in_process`.

### `ofe serve` with the check runner: `deploy/compose.yml`

[`deploy/compose.yml`](deploy/compose.yml) runs `ofe serve` and `ofe runner` from the released OFE image (`ghcr.io/open-fitness-framework/off-engine:0.3.0`). Plug-in code runs only in the runner: no network, no secrets, read-only root filesystem, no capabilities, `no-new-privileges`, sharing only the job volume with the `ofe` service; the runner process has a 512 MiB heap, each check worker at most `checkWorkerMaxHeap` 1 GiB, the container 2 GiB and 2 CPUs, and the runner runs at most two statements at once (`OFE_CHECK_PARALLELISM`; section [9](#9-measured-limits)); the `ofe` service needs no limit of its own, because since OFE 0.3.0 a job's deadline follows the runner's settings. The file takes four inputs; everything else (issuer, public base URL, gateway) is an `example.org` placeholder with a comment, which you replace with your own values.

1. **Plug-in and artifact directories**, mounted read-only into **both** containers. They must have identical bytes in both: the OFE and the runner compare their check registries (definitions and JAR digests) when they connect, and a difference keeps `/readyz` at 503 and runs no job. Owned by root, so neither service can change what it trusts:

   ```sh
   sudo install -d -m 0755 /srv/ofe/plugins /srv/ofe/artifacts
   sudo cp target/local/plugins/off-checks-inspire-tn-*.jar /srv/ofe/plugins/
   sudo cp -R artifacts/. /srv/ofe/artifacts/
   ```

2. **The plug-in allowlist**, set in both containers to the JAR's entry from `ofe checks list` (above). A JAR that is not listed stops both services with `PLUGIN_NOT_ALLOWED`.

3. **The signing key**, a Compose secret read from a file outside the repository. Generate it once, never at container start: consumers verify your reports with the published public key, so the key must outlive the container. `ofe serve` runs as uid 10001 and refuses a key file that others can read, so the file belongs to 10001 with mode 0600; the image itself can generate it:

   ```sh
   sudo install -d -o 10001 -g 10001 -m 0700 /srv/ofe/secrets
   docker run --rm --network none --user 10001:10001 -v /srv/ofe/secrets:/out \
     ghcr.io/open-fitness-framework/off-engine:0.3.0 \
     ofe keys generate --issuer https://ofe.example.org/issuer --out /out/signing-key.jwk
   ```

   Back the key up in your secret store, and publish the JWKS (`/.well-known/jwks.json` of the running OFE).

4. **Start** with the four inputs and wait for readiness:

   ```sh
   export OFE_PLUGIN_SOURCE=/srv/ofe/plugins
   export OFE_ARTIFACT_SOURCE=/srv/ofe/artifacts
   export OFE_PLUGIN_ALLOWLIST="$(cat target/local/plugin-allowlist)"
   export OFE_SIGNING_KEY_SOURCE=/srv/ofe/secrets/signing-key.jwk
   docker compose -f deploy/compose.yml up --detach --wait
   curl -fsS http://127.0.0.1:8080/readyz
   ```

`/readyz` answers 200 once the runner has loaded the plug-in and agrees with the OFE. Jobs are submitted through the OFE's job API with a token of your authentication gateway; see [off-engine's README](https://github.com/open-fitness-framework/off-engine) and its `docs/operations.md` for the job API, the gateway settings, the data volume to back up and every other setting. The CI job `Service path (Docker)` starts this file with test values (`ComposeExampleIT`).

### Alternative: the derived image

[`deploy/derived-image/Dockerfile`](deploy/derived-image/Dockerfile) builds the released OFE image with the plug-in JAR in `/opt/ofe/plugins` and `artifacts/` in `/opt/ofe/artifacts`, so both services get identical bytes from the image instead of mounts:

```sh
docker build -f deploy/derived-image/Dockerfile \
  --build-arg PLUGIN_JAR=target/off-checks-inspire-tn-<version>.jar -t off-checks-inspire-tn-ofe .
```

Use it in place of `ghcr.io/open-fitness-framework/off-engine:0.3.0` for both services and drop the two directory mounts; the allowlist entry stays the JAR's SHA-256. The image is not published; build it yourself.

## 8. Trust

Installing a plug-in JAR is a **trust decision**: its code runs with the permissions of the process that loads it. What runs where:

- **CLI and `checks.runner=local`:** `ofe assess`, `ofe checks list --verify` and `ofe serve` with `checks.runner=local` load the plug-in's classes into the process that holds the issuer's signing key. All plug-in code runs there, and the OFE warns with `checks.plugins_in_process`.
- **`ofe serve` with the check runner** (the default, `checks.runner=remote`, as in `deploy/compose.yml`): the OFE reads only the plug-in manifests and the definition documents they name, and never loads plug-in code. Plug-in code runs only in fresh check workers in the runner, one set per job, in a container with no network and no secrets.
- **OFE releases without off-engine PROJ-19** (0.1.0 included) read no plug-in manifest and load plug-in code in the OFE process even with the runner, next to the signing key. That is why this plug-in has never supported them (minimum version: section [7](#7-installing-in-an-ofe)).
- **The plug-in allowlist** (`OFE_PLUGIN_ALLOWLIST`, `--plugin-allow`) limits the OFE and the runner to the exact JAR builds named by their SHA-256: an unlisted JAR is refused with `PLUGIN_NOT_ALLOWED` before it is opened. Set it for every OFE that serves.

The plug-in itself uses no network and starts no processes (forbidden-apis), writes only into its output directory and keeps no state between assessments; the tests check this, and the source is here to review.

## 9. Measured limits

**Design target:** 1 million road links with their nodes and network properties, about 5 GB of GML in up to 100 files, each check within the OFE's default check timeout of 10 minutes on 2 CPUs and within a 2 GiB runner memory limit.

**Measured figures** (PROJ-10's performance job on a GitHub-hosted runner, recorded in [docs/operations.md](docs/operations.md#13-performance-job-proj-10), section 13). The first full run on `main` after PROJ-14: **2026-12-08, commit `550ec74`** ([run 48131099480](https://github.com/open-fitness-framework/off-checks-inspire-tn/actions/runs/48131099480)). Setup: runner with 4 CPUs and 15.6 GiB; container with 2 CPUs and 2 GiB, JVM heap 1.5 GiB, parallelism 2. Dataset: 97 files, 5.05 GB, 1,000,000 road links, 5,850,001 objects. **Passed** on both variants with the expected results; every count of the defect variant equals the planted count.

| Check | Valid: wall time | Valid: result | Defect: wall time | Defect: result |
|---|---|---|---|---|
| XML schema conformity | 2 min 32 s | `earl:passed` | 2 min 35 s | `earl:failed` |
| Codelist conformance | 1 min 12 s | value 1 | 1 min 19 s | value 0.999 |
| Reference resolution | 2 min 16 s | `earl:passed` | 2 min 26 s | `earl:failed` |
| Link–node geometry | 1 min 28 s | `earl:passed` | 1 min 32 s | `earl:failed` |
| Whole assessment | 4 min 5 s | | 4 min 12 s | |
| Peak memory without page cache | 1.57 GiB (within 1.6 GiB) | | 1.61 GiB (marked over budget) | |

Every check is within the 5-minute budget on both variants. The peak memory is the container's, with the JVM allowed a 1.5 GiB heap: it shows that the design target fits the 2 GiB limit, not how small a heap would do. A smaller heap was measured only for the two resolution checks, each alone: reference resolution passes with 0.4 GiB (and with 320 MiB); link–node geometry passes with 0.4 GiB and runs out of memory at 320 MiB; PROJ-14's worst-case reference statement (no `targetTypes`, every `inspireId` indexed) needs between 480 and 614 MiB.

**Runner sizing of `deploy/compose.yml`:** runner limited to 2 CPUs and **two statements at once** (`OFE_CHECK_PARALLELISM` in the runner, whatever the host's CPUs; since OFE 0.3.0 the `ofe` service takes a job's deadline from the runner's settings and needs no limit of its own), runner process heap 512 MiB, `checkWorkerMaxHeap` 1 GiB (off-engine's default), runner container 2 GiB. off-engine's sizing rule: container memory ≥ runner process (heap + about 150 MiB) + workers per job × (`checkWorkerMaxHeap` + about 150 MiB). OFE 0.3.0 starts one worker per Java source a job uses, so a job with only this plug-in's checks, as the example profile, starts one: 662 MiB + 1,174 MiB ≈ 1.8 GiB, within 2 GiB.

This sizing is **measured by the performance job at the design target** in the runner layout (PROJ-15): `deploy/compose.yml` as it is, one job with the four checks through `ofe serve` and the runner, recorded in [docs/operations.md](docs/operations.md#13-performance-job-proj-10), section 13. **Runner layout:** the full run on the pull request that moved to OFE 0.3.0 (#64): **2026-12-10, commit `7f210d0`**, merged to `main` as `a7270d6` with the same content ([run 48502676144](https://github.com/open-fitness-framework/off-checks-inspire-tn/actions/runs/48502676144)). Setup: runner with 4 CPUs and 15.6 GiB; `deploy/compose.yml` as it is (runner container with 2 CPUs and 2 GiB, runner heap 512 MiB, `checkWorkerMaxHeap` 1 GiB, two statements at once in the runner), OFE 0.3.0, the dataset downloaded over HTTPS on loopback; beside it the in-process figures of the same run. **Passed** on both variants in both layouts with the expected results; every count of the defect variant equals the planted count in both layouts.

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

Memory fits with room to spare: the runner container peaks at about 1.1 GiB of its 2 GiB. Each check takes about 1.2 times as long as in-process on the same runner, every check is within the 5-minute budget, and a job at the design target takes about 5 minutes. With OFE 0.2.0 each check took about three times as long, because its check workers ran without the optimizing JIT compiler ([off-engine#98](https://github.com/open-fitness-framework/off-engine/issues/98)); section 13 of the operations document keeps those figures. The in-process peak of 1.61 GiB on the defect variant is marked over budget by 0.01 GiB; it follows the 1.5 GiB heap the JVM is allowed in-process, not what the checks need. More CPUs help only together with a larger worker heap and container: the four checks of a job share the one worker's heap, so more statements at once need a larger `OFE_CHECK_WORKER_MAX_HEAP` and `mem_limit`, not only more CPUs. Still calculated, not measured:
- a profile whose reference statement indexes every identifier (PROJ-14's worst case) needs a larger worker heap: raise `OFE_CHECK_WORKER_MAX_HEAP` and the runner's `mem_limit` by the same amount;
- a profile that also uses the OFE's built-in checks starts a second worker in the runner container: add about 1.2 GiB (`checkWorkerMaxHeap` + about 150 MiB) to `mem_limit`.

**Two memory figures (PROJ-16).** Since PROJ-16 the performance job shows two memory figures. The **peak live heap** is what the checks keep alive: the heap still in use right after a full garbage collection, at its largest over the assessment (the harness adds extra full collections to take it, spaced so that their pauses take at most about 5 % of the time; no JVM option). It is judged against the worker heap operators deploy: within budget at most 80 % of `checkWorkerMaxHeap` in `deploy/compose.yml` (0.8 GiB of 1 GiB), marked over budget above, never failed; it is the early warning that the runner's 1 GiB worker is getting tight. The **container peak** is what the container used; in-process it follows the JVM's 1.5 GiB heap limit, not the checks, which is why the in-process figures above sit at 1.57 to 1.61 GiB and the 1.61 GiB was marked over the old 1.6 GiB budget: an effect of the heap limit, not of the checks. It is now shown without a mark in-process; the runner layout keeps its 1.6 GiB container budget, and a memory kill still fails a run. The worker's own live heap in the runner layout cannot be measured (the OFE fixes its JVM options).

**Peak live heap:** the full run on the PROJ-16 pull request (#69): **2026-12-10, commit `64cc057`**, merged to `main` as `56755f0` with the same content ([run 48551069179](https://github.com/open-fitness-framework/off-checks-inspire-tn/actions/runs/48551069179)). Setup as for the runner layout figures above, on a faster runner than run 48502676144's.

| Figure | Valid | Defect |
|---|---|---|
| Peak live heap (what the checks keep alive) | 0.43 GiB (within 0.8 GiB) | 0.43 GiB (within 0.8 GiB) |
| Full collections, all requested by the measurement, and their pauses | 89, 1.6 s | 86, 1.5 s |
| In-process container peak without page cache (shown, not judged) | 1.41 GiB | 1.44 GiB |
| In-process assessment | 2 min 37 s | 2 min 32 s |
| Runner layout: job from submission to issued report | 2 min 54 s | 2 min 47 s |
| Runner layout: container peak without page cache | 1.06 GiB (within 1.6 GiB) | 1.08 GiB (within 1.6 GiB) |

The checks keep at most 0.43 GiB alive at once, less than half of the worker's 1 GiB heap. The measurement's own cost is the pauses of its full collections, about 1 % of the assessment; [docs/operations.md](docs/operations.md#13-performance-job-proj-10), section 13, compares the check times with the run before it.

## 10. Replacing the checks with your own

The repository is meant to be copied. Five steps take you from this plug-in to your own:

1. **Copy the repository.** Use GitHub's "Use this template" where the repository is marked as a template; otherwise clone it and start a new history (`git clone --depth 1`, remove `.git`, `git init`).
2. **Rename everything that names this plug-in.** Move all ids under your own domain, never under `open-fitness-framework.org`:
   - the Maven coordinates (`groupId`, `artifactId`, `name`, `url`, `scm`, developers) and the `Automatic-Module-Name` in `pom.xml`;
   - the base package `org.openfitnessframework.off.checks.inspire.tn` in `src/main/java/` and `src/test/java/`, including the relocation prefix of bundled libraries (`.shaded`) in `pom.xml`;
   - every check id and definition id, in every place they appear: the plug-in manifest `src/main/resources/META-INF/ofe/plugin-manifest.json`, the service file `src/main/resources/META-INF/services/org.openfitnessframework.off.engine.spi.Check`, the definition documents in `src/main/resources/definitions/`, the definition pins in `PinnedDefinitions`, and the check classes (for example `XmlSchemaConformityCheck`).
3. **Remove what belongs to INSPIRE TN:** the four checks (`org.openfitnessframework.off.checks.inspire.tn.schema`, `org.openfitnessframework.off.checks.inspire.tn.codelist`, `org.openfitnessframework.off.checks.inspire.tn.reference`, `org.openfitnessframework.off.checks.inspire.tn.topology` and `org.openfitnessframework.off.checks.inspire.tn.resolution`), their definitions in `src/main/resources/definitions/` and their tests, the vendored artifacts in `artifacts/` with `scripts/build-schema-bundle` and `scripts/fetch-codelists`, the fixtures in `src/test/resources/fixtures/`, the performance dataset (`src/test/resources/performance/`, `.github/workflows/performance-statements.json`, `RoadDatasetGenerator`), and the entries in `NOTICE`. Keep `org.openfitnessframework.off.checks.inspire.tn.gml` and `org.openfitnessframework.off.checks.inspire.tn.evidence` if your checks read GML or group findings.
4. **Keep the build, the quality gates, CI and the test support:** `pom.xml` with its gates, `src/build/forbidden-apis.txt`, `.github/workflows/ci.yml` and `.github/scripts/`, and the test support in `src/test/java/org/openfitnessframework/off/checks/inspire/tn/plugin/`: the engine harness `EngineHarness`, the manifest consistency test `ManifestConsistency`, the definition pins `PinnedDefinitions` with `DefinitionPinsTest`, and the JAR content rules `JarContentRules`.
5. **Add your first check, starting from the sample plug-in.** `src/test/sample/plugin/java/org/example/ofe/sample/SampleCheck.java` is a complete small check with its definition document in `src/test/sample/plugin/resources/definitions/`; `SamplePlugin` builds it into a JAR and `EngineHarnessIT` runs it through the OFE. Copy it into your package, write its definition (`docs/design-system.md` says what a definition must contain), list it in the manifest and the service file, pin its definition, and test it through `EngineHarness` as `CodelistConformanceIT` does for this plug-in.

`./mvnw -B verify` then tells you what still disagrees: the manifest consistency test names every mismatch between manifest, service file, classes and definition documents.

## 11. Third-party files and their terms

The repository vendors third-party files in `artifacts/`. They are not part of the plug-in JAR, are never modified and keep their own terms. [`NOTICE`](NOTICE) is authoritative: it names each group's source, terms and retrieval date, and the file lists next to the archives give every file's URL and SHA-256.

| Group | Files | Source | Terms |
|---|---|---|---|
| 1. INSPIRE schemas | in the TN Road schema bundle (base 3.3, gn 4.0, net 4.0, tn 4.0, tn-ro 4.0) | https://inspire.ec.europa.eu/schemas/ | CC BY 4.0, under Commission Decision 2011/833/EU; © European Union |
| 2. OGC schemas: GML 3.2.1, WFS 2.0, FES 2.0 (filter), OWS 1.1.0 | in the TN Road schema bundle | https://schemas.opengis.net/ | OGC Software License |
| 3. ISO 19139 schemas (gmd, gco, gss, gts, gsr) | in the TN Road schema bundle | https://schemas.opengis.net/iso/19139/ | © ISO, all rights reserved; redistributed unmodified only as required to implement the standard (offline validation), not as a schema location for others |
| 4. W3C schemas: XLink (xlink.xsd) and the XML namespace (xml.xsd) | in the TN Road schema bundle | https://www.w3.org/ | W3C Document License |
| 5. INSPIRE registry codelists | `artifacts/inspire-codelist-*-2026-12-08.en.json` | http://inspire.ec.europa.eu/codelist | CC BY 4.0 (parts that count as metadata: CC0 1.0); © European Union |

The schema bundle is `artifacts/inspire-tn-ro-4.0-schemas-2026-12-07.zip` (groups 1 to 4, retrieved 2026-12-07 with `scripts/build-schema-bundle`); the codelists were retrieved on 2026-12-08 with `scripts/fetch-codelists`. Because of ISO's terms, the bundle is distributed only with the plug-in (this repository and the artifacts archive of each GitHub Release), never as a schema location of its own: if you take it into your plug-in, keep it that way.
