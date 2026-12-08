# Briefing: OFF checks for INSPIRE Transport Networks (`off-checks-inspire-tn`)

**Status:** draft for `/init` · **Specification:** [Open Fitness Framework (OFF) 0.3 draft](https://github.com/open-fitness-framework/off-specification/blob/main/spec/0.3/open-fitness-framework-spec.md) · **Builds on:** the check SPI of the [OFF Engine](https://github.com/open-fitness-framework/off-engine) (`off-engine-spi`) and the plug-in manifest of off-engine PROJ-19, and [`off-core`](https://github.com/open-fitness-framework/off-core)

## 1 Context

The OFF Engine (OFE) runs fitness checks on a data snapshot and issues signed fitness reports. It produces evidence and never decides fitness. It ships two first checks, schema conformity against a JSON Schema and attribute completeness, for CSV and GeoPackage. Domain checks are added as **check plug-ins**. The OFE briefing named INSPIRE topology as one of the first planned plug-ins.

This project has two jobs:

1. **A working check set** for INSPIRE Transport Networks, theme Road, datasets in GML. With it, an issuer can produce OFF reports about schema conformity, codelist use, reference integrity and network geometry of such a dataset.
2. **The reference template** for issuers and other implementers who write their own check plug-ins. It shows the project layout, definitions, pinned artifacts, tests, packaging and installation in an OFE, so that someone can copy the repository and replace the checks.

## 2 Users

- **Issuers and assessment providers** (national mapping and road agencies, data publishers, validation services) who want to issue OFF reports about INSPIRE TN Road datasets.
- **Plug-in authors** who copy this repository as the starting point for their own checks.
- **Profile authors** who write fitness profiles for INSPIRE TN Road data that pin this project's definitions and artifacts.
- **Operators** who install the plug-in into an OFE, on the CLI or in `ofe serve` with the check runner.

## 3 Responsibilities and scope of the first version

### 3.1 Plug-in kind and packaging

- **A Java in-process plug-in** against `off-engine-spi` (off-engine PROJ-6):
  - each check implements `org.openfitnessframework.off.engine.spi.Check` and is registered in `META-INF/services/org.openfitnessframework.off.engine.spi.Check`;
  - the plug-in is one JAR that the operator puts into the OFE's plug-in directory (`pluginDirectory`, `OFE_PLUGIN_DIR`, `--plugin-dir`).
- **A plug-in manifest in the JAR** (off-engine PROJ-19):
  - every plug-in JAR carries `META-INF/ofe/plugin-manifest.json` in the format `https://open-fitness-framework.org/ofe/plugin-manifest/v1` (`ofe plugin-manifest` prints its JSON Schema): `format` and `checks`, each check with `id`, `version` and `definitions`, each definition with `definition` (its `ArtifactRef`), `path` (the definition document inside the JAR) and `definitionPlugin` (whether the check supplies a `DefinitionPlugin` for it);
  - the OFE refuses a JAR without a valid manifest in every mode (`PLUGIN_MANIFEST_INVALID`), on the CLI as well as in `ofe serve`;
  - definition documents come only from the manifest's `path`s; the OFE never calls the check's `openDefinition` for a plug-in JAR;
  - wherever the classes are loaded (the CLI, `checks.runner=local`, the check runner, `ofe checks list --verify`), each check's id, version, definitions and `DefinitionPlugin`s must equal its manifest entry, and the service file and the manifest must list the same checks; otherwise startup fails with `PLUGIN_MANIFEST_MISMATCH`.
- **Why Java, not an external check (off-engine PROJ-11):** these checks need pinned artifacts (the schema bundle, codelists) named by `ArtifactRef` in their parameters. Only Java checks get digest-verified, read-only access to them (`CheckContext.artifact(ref)`); external check protocol v1 has none. The JDK's XML schema validation and JTS are also available in Java. off-engine's roadmap item PROJ-24 (external check protocol v2 with artifact access, no spec yet) would make a separate-process external check a later alternative; the first version stays a Java plug-in.
- **Own dependencies are shaded and relocated.** The OFE loads each plug-in JAR with its own class loader whose parent is the engine's class loader, and the OFE's runnable JAR does not relocate its libraries. A library the engine already contains (for example Jackson) therefore always comes from the engine; the plug-in's own libraries (for example JTS) must be relocated so that they never collide.
- **The SPI's rules apply** (Javadoc of `off-engine-spi`):
  - check ids are absolute URIs;
  - every check declares the exact definitions it implements (`ArtifactRef`: id and digest) and ships the definition documents in its JAR at the manifest's paths;
  - checks are thread-safe, keep no global mutable state, use no network and start no processes;
  - they respect the deadline and thread interruption;
  - they write evidence only into their output directory.
- **Registration is eager, execution is on demand.** At startup the OFE (and separately the check runner) reads every plug-in JAR's manifest, verifies every definition against its digest and computes a registry digest that also covers each JAR's SHA-256; any problem stops startup. Where classes are loaded, every check is also instantiated and compared with its manifest; `ofe serve` with the runner loads no plug-in classes at all. A check's `execute` runs only for a statement whose definition matches exactly. Constructors stay cheap; expensive setup (compiling the schema set, loading codelists) happens inside `execute`, keyed by the pinned artifact.

### 3.2 Input

- **Data:** INSPIRE TN Road datasets in GML 3.2.1 following the application schema [Road Transport Network 4.0](https://inspire.ec.europa.eu/schemas/tn-ro/4.0/RoadTransportNetwork.xsd), with the [Common Transport Elements 4.0](https://inspire.ec.europa.eu/schemas/tn/4.0/CommonTransportElements.xsd) and the Generic Network Model it builds on.
- **Snapshots:**
  - a single GML file (`content` snapshot);
  - a directory of several GML files (`manifest` snapshot); the OFE passes the list of files the check may read. National datasets are often split by feature type or area, so references and topology must work across files.
- **Streaming:** large national networks are read with StAX in bounded memory; no check loads a whole document tree.
- **Hardened XML:** no DTDs, no external entities, no XInclude, nothing fetched. `xsi:schemaLocation` and any other schema the data declares are ignored; only pinned artifacts count.

### 3.3 Four checks and their definitions

Each check implements one `AssertionDefinition` document (OFF 0.3 §7.1) written by this project. Definitions use the OFF namespace (`https://open-fitness-framework.org/defs/…`) and check ids `https://open-fitness-framework.org/ofe/checks/…`. The exact ids, kinds and parameters are decided per feature with `/write-spec`; the names below are proposals.

Three definitions are **generic**: they say nothing about INSPIRE, and the INSPIRE specifics come in as parameters from the fitness profile. Only the topology definition is specific to transport networks.

1. **XML schema conformity** (generic, test; proposed `…/defs/xml-schema-conformity/1.0`)
   - Every GML file of the snapshot validates against a pinned XML Schema set.
   - Parameter `schema`: the `ArtifactRef` of a **schema bundle**, one archive with the entry schema (here tn-ro 4.0) and every schema it imports (tn, the network model, base types, GML 3.2.1, the ISO 19139 schemas, xlink, …). Imports are resolved only from the bundle.
   - Evidence: a validation log with file, line, column and message, never element contents. The definition states how warnings, validator limits and very many errors are handled.
2. **Codelist conformance** (generic; proposed `…/defs/codelist-conformance/1.0`)
   - Coded values, in INSPIRE given as `xlink:href` to codelist registry URIs such as `http://inspire.ec.europa.eu/codelist/FormOfWayValue/singleCarriageway`, are values of pinned codelists.
   - Parameters: which property is bound to which codelist (`ArtifactRef` of a codelist snapshot, for example exported from the [INSPIRE registry](https://inspire.ec.europa.eu/codelist)), and how extensible codelists and void values (`nilReason`) count.
   - Proposed kind: a measurement (share of valid coded values), so that each profile sets its own threshold. To be decided in the spec.
3. **Reference resolution** (generic, test; proposed `…/defs/xml-reference-resolution/1.0`)
   - Every reference that points into the dataset resolves to an object of the snapshot, also across files. This covers the link–node references of the network (`net:startNode`, `net:endNode`) and other object references.
   - Parameters: which properties are checked and which reference forms count as internal (local `#id`, the dataset's own identifier URIs).
   - References to objects outside the snapshot cannot be resolved without network access. The definition states how they count (proposal: counted and reported, never a failure).
4. **Network geometry topology** (TN-specific, test; proposed `…/defs/inspire-tn/link-node-geometry/1.0`)
   - For every road link with resolved start and end node, the first and last point of the link's centreline geometry coincide with the referenced node's point geometry **within a configurable tolerance** (parameter `tolerance`, with its unit).
   - Links whose node references do not resolve are not judged here: that is the reference resolution check's job; they are counted as not assessable.
   - Geometry without a geometry library: only end points and distances are needed (the PROJ-8 spec dropped JTS). Evidence: the offending links by `gml:id` with the measured distance, never attribute values.
   - The definition states how coordinate reference systems are handled (a tolerance in metres on geographic coordinates such as ETRS89), how multi-part link geometries and 3D coordinates count.

Reading GML, indexing objects by `gml:id` and identifier, and resolving references is shared code, used by checks 3 and 4.

### 3.4 Pinned artifacts and example profile

- **Artifact directory** (`artifacts/`, with an `artifacts.json` index in the OFE's format):
  - the TN Road schema bundle;
  - snapshots of the codelists the example profile binds (for example form of way, form of road node, road surface category, link direction, access restriction); functional road class is an XSD enumeration in TN Road 4.0 and is covered by the XML schema conformity check;
  - an example fitness profile.
- **Example fitness profile** for a purpose such as "routing on the national road network": it pins the four definitions and the artifacts, with example conditions. The OFE never reads the conditions; evaluators do.
- **Publishing:** the OFE publishes only the definitions it ships itself (off-engine PROJ-18). This project publishes its own definitions to the OFC ([off-catalogue](https://github.com/open-fitness-framework/off-catalogue)), so that profiles and consumers can resolve them.

### 3.5 Template role

The README walks a plug-in author through the project:

- **Layout and build:**
  - the Maven build with `off-engine-spi` in `provided` scope;
  - the shaded and relocated JAR;
  - the service file and the plug-in manifest (`META-INF/ofe/plugin-manifest.json`), kept consistent by a test;
  - a test that pins each definition's digest.
- **Tests:**
  - unit tests per check;
  - integration tests that run the checks through the real registry and execution API (`off-engine-core` in test scope);
  - end-to-end tests with the released `ofe` JAR that verify the report with `off-core`:
    - `ofe checks list --plugin-dir …` reads only the manifest, runs no plug-in code and shows the JAR's SHA-256;
    - `ofe checks list --verify --plugin-dir …` loads the classes and confirms that they match the manifest;
    - `ofe assess --plugin-dir … --artifact-dir …`.
- **Installation in an OFE:**
  - on the CLI;
  - in `ofe serve` with the check runner: plug-in and artifact directories mounted read-only into **both** the `ofe` and the `runner` container with identical contents (the registry digest covers the JAR's bytes), otherwise the runner's `hello` does not match and `/readyz` stays 503;
  - as a derived image `FROM ghcr.io/open-fitness-framework/off-engine:<version>`.
- **Trust:** installing a plug-in JAR is a trust decision. In OFE releases without off-engine PROJ-19, 0.1.0 included, the OFE process loads plug-in JARs to build its registry even with the check runner, so static initialisers, constructors, the metadata methods and any `DefinitionPlugin` run next to the signing key; off-engine's `docs/operations.md` and `docs/stack.md` already say so. off-engine PROJ-19 closes this gap: with the runner, the OFE registers plug-in checks from their manifests and runs no plug-in code; `execute` and `DefinitionPlugin`s run only in the runner (runner protocol v3). The CLI and `checks.runner=local` still run all plug-in code in the process that holds the signing key and warn about it once at startup (`checks.plugins_in_process`). The README explains this to operators and authors.
- **Fixtures:** small synthetic TN Road datasets, each changing exactly one thing:
  - a valid dataset;
  - a schema error;
  - an unknown codelist value;
  - a dangling node reference;
  - a node just within and one just beyond the tolerance;
  - the valid dataset split across several files.

## 4 Out of scope for the first version

- Other TN subthemes (rail, water, air, cable) and other INSPIRE themes.
- Metadata validation, network services, other encodings than GML (for example GeoPackage encodings of INSPIRE data).
- Full INSPIRE conformance testing, or replacing the [INSPIRE Reference Validator](https://inspire.ec.europa.eu/validator/test-selection/index.html). These checks produce evidence for four aspects; they make no statement that a dataset "is INSPIRE compliant".
- Further topology rules (duplicate nodes, dangling links, connectivity of the whole network, planarity); later definitions.
- Deciding fitness or reading thresholds.
- Fetching anything at check time: schemas, codelists, external references.
- Changes to the OFE. Gaps in the SPI become issues in off-engine; ambiguities of OFF become issues in the specification repository.

## 5 Constraints

- **Language and build:** Java 21 and Maven, with the same conventions as off-engine (formatting, Error Prone and NullAway, forbidden-apis rules against network and process APIs, coverage, Javadoc). To be confirmed at `/init`.
- **OFE version:** the plug-in targets the first OFE release that contains off-engine PROJ-19, not 0.1.0. That release refuses JARs without a plug-in manifest and is the first in which the plug-in runs isolated from the signing key in `ofe serve`.
- **Dependencies:** the released `org.open-fitness-framework:off-engine-spi` and `off-core` from Maven Central, pinned; `off-engine-core` and the runnable `ofe` JAR only for tests.
- **License:** Apache 2.0, as the other OFF repositories. The INSPIRE schemas and codelists keep their own terms; their redistribution in this repository is to be confirmed.
- **Data protection:** TN data is rarely personal data, but evidence follows the OFE's rule anyway: identifiers, positions and counts, never attribute values.
- **Limits:** the OFE stops a check at its deadline (default 10 minutes, configurable) and the runner has memory limits. The checks must handle a national road network within documented limits.
- **Factory runtime:** the factory image ships Node and Python only, so a `.factory/Dockerfile` with a JDK is needed, as in off-engine.

## 6 Success criteria

- `ofe checks list --plugin-dir …` with the first OFE release that contains PROJ-19 lists the four checks with their definitions and digests from the manifest, and `ofe checks list --verify` confirms that the classes match it.
- `ofe assess` with the example profile on the valid fixture produces a report in which all four statements pass. Each broken fixture changes exactly the record it targets.
- The reports verify with `off-core`, and evaluating them with `off-core` against the example profile gives the expected decisions: FIT for the valid fixtures, NOT_FIT on exactly the broken requirement (PROJ-9).
- The same assessment runs through `ofe serve` and `ofe runner` with the plug-in and artifact directories mounted read-only.
- No check opens a network connection or starts a process (build rules and a test without network).
- A plug-in author can build their own plug-in from the README and this repository alone.

## 7 Candidate feature map

| # | Feature | Depends on |
| --- | --- | --- |
| 1 | Plug-in skeleton: Maven build, shaded JAR, SPI wiring, plug-in manifest, definition digest and manifest consistency tests, engine integration test harness | off-engine-spi, off-engine PROJ-19 |
| 2 | GML reading: hardened StAX, single file and directory snapshots, object index by `gml:id` and identifier | 1 |
| 3 | XML schema conformity with a pinned schema bundle, and the TN Road schema bundle | 1 |
| 4 | Codelist conformance with pinned codelists, and the TN Road codelist snapshots | 2 |
| 5 | Reference resolution | 2 |
| 6 | Network geometry topology with tolerance | 2, 5 |
| 7 | Example profile, fixtures and end-to-end tests with the released OFE (CLI and serve with runner) | 3, 4, 5, 6 |
| 8 | Template documentation and installation examples (CLI, Compose, derived image) | 7 |
| 9 | Release (plug-in JAR, artifacts) and publishing the definitions to the OFC | 7 |

## 8 Open questions for `/init`

- **OFE version to pin while PROJ-19 is not released:** the `Check` SPI stays unchanged in PROJ-19, so the code could compile against `off-engine-spi` 0.1.0; but only an `off-engine-core` (integration tests) and an `ofe` JAR (end-to-end tests) with PROJ-19 read and check the manifest. Options: wait for the release, use a snapshot or pre-release of off-engine, or build against 0.1.0 and switch the tests once PROJ-19 is released.
- **Delivery:** plug-in JAR on GitHub Releases, Maven Central, a derived image, or several of them.
- **Codelist conformance:** test or measurement; treatment of extensible codelists and void values.
- **Reference resolution:** which reference forms count as internal; how references outside the snapshot count.
- **Topology:** CRS handling and the unit of the tolerance; multi-part and 3D geometries.
- **INSPIRE artifacts:** may the schemas and codelists be redistributed here, and who publishes the schema bundle and codelist snapshots to the OFC (this project, or only their digests)?
- **Alignment:** which tests of the INSPIRE abstract test suite for Transport Networks each definition corresponds to, so that results can be compared with the INSPIRE Reference Validator.
- **Limits:** target size of a national road network (links, file size) and the time and memory budget for it.
