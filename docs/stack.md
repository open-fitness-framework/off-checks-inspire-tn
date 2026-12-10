# Stack

> Decided with `/init` on 2026-12-07. The Software Factory reads this file before every architecture, build and QA phase and follows it. Conventions follow off-engine's `docs/stack.md` wherever this file says nothing else.

- **Language / runtime:** Java, minimum version 21 (`maven.compiler.release=21`, `.java-version` `21`); CI tests on Java 21 and 25. The plug-in runs inside the OFE's JVM (CLI, `checks.runner=local`) or the check runner's JVM.
- **Framework:** none. One Maven module that implements the OFE check SPI (`org.openfitnessframework.off.engine.spi.Check`), registered through `META-INF/services` and declared in the plug-in manifest `META-INF/ofe/plugin-manifest.json` (off-engine PROJ-19, format `https://open-fitness-framework.org/ofe/plugin-manifest/v1`).
- **UI:** none. The public surface is the four checks, their `AssertionDefinition` documents, their parameters and their evidence (`docs/design-system.md`).
- **Data storage:** none. Checks read the snapshot files and the pinned artifacts the OFE hands them and write evidence only into their output directory. Caches (compiled schema set, loaded codelists, object index) live only inside one `execute` call.
- **Migration tool:** none (no database).
- **Login:** none.
- **Libraries:**
  - `provided` (supplied by the OFE at runtime, never bundled):
    - `org.open-fitness-framework:off-engine-spi` (0.1.0 at `/init`, 0.2.0 since PROJ-9, 0.3.0 since 2026-12-10): the check SPI;
    - `org.open-fitness-framework:off-core` (0.1.0, the version OFE 0.3.0 uses): model, strict JSON (`OffJson`), `ArtifactRef`, digests, `Validation`;
    - `org.jspecify:jspecify` (`@NullMarked`, `@Nullable`);
    - Jackson 3, only through off-core and the SPI; never used directly.
  - bundled: none. A runtime library a later feature needs is shaded and relocated under `org.openfitnessframework.off.checks.inspire.tn.shaded` (PROJ-3's test sample proves the mechanism). JTS was planned for the topology check and dropped with the PROJ-8 spec (2026-12-07): the check needs only end points, a planar and a geodesic distance.
  - from the JDK (`java.xml`): StAX for streaming reads, `javax.xml.validation` for XML Schema validation. Hardened: no DTDs, no external entities, no XInclude, no external schema or DTD loading (`ACCESS_EXTERNAL_*` empty), secure processing on; imports are resolved only from the pinned schema bundle through an `LSResourceResolver`; `xsi:schemaLocation` in the data is ignored.
  - No logging library: checks report only through their results, limitations and evidence.
  - A new runtime library needs a decision in a spec and an entry here; every bundled library is shaded and relocated.
- **OFE version:** builds against **0.3.0** (released 2026-12-10; PROJ-9 pinned 0.2.0, the first OFE release with PROJ-19): with the check runner it gives every statement its full check timeout and runs check workers with the optimizing JIT compiler (off-engine #97, #98). **Minimum supported OFE version: 0.3.0** (`CHANGELOG.md`); OFE 0.2.x is served by plug-in 0.1.0; OFE 0.1.0 is not supported (it has no plug-in manifest and runs plug-in code next to the signing key). `off-engine-spi`, `off-engine-core`, the runnable `ofe` JAR of the end-to-end tests and the image tag of `deploy/derived-image/Dockerfile` always use the same version (`off-engine.version` in `pom.xml`; `DerivedImageTest`); PROJ-12 (release) builds against that pin. The `Check` SPI is unchanged by PROJ-19; the manifest is a file in the JAR.
- **Tests:**
  - JUnit 5 + AssertJ for unit tests;
  - integration tests that run the checks through the real registry and execution API of `off-engine-core` (test scope, same version as the SPI): the engine harness (`src/test/java/…/tn/plugin/EngineHarness`, PROJ-3) loads the packaged JAR from a plug-in directory and runs a full, signed `assess`; harness tests are failsafe `*IT` tests after `package`, never against `target/classes`;
  - plug-in JAR tests (PROJ-3, `PluginJarIT`): entry-by-entry content rules, the manifest consistency test (off-engine PROJ-19 format v1 plus our own rules) and the definition pin list `PinnedDefinitions` (every definition `ArtifactRef` of the main JAR); a sample plug-in built from `src/test/sample/` at test time proves them, including one broken sample per consistency rule;
  - end-to-end tests (PROJ-9, package `…tn.e2e`): the CLI path (`CliPathIT`, failsafe, in every `verify`) starts the runnable `ofe` JAR (`org.open-fitness-framework:off-engine-cli:<version>:jar:all`, copied from Maven Central into `target/ofe/ofe.jar` by `maven-dependency-plugin` at build time, never on a class path) as a separate process with `--plugin-dir` and `--artifact-dir`, and verifies and evaluates the reports with off-core against the example profile `artifacts/profiles/inspire-tn-road-routing-1.json`; the service path (`ServicePathIT`, only with `-Dofe.e2e.service=true`, CI job `Service path (Docker)`) runs `ofe serve` and `ofe runner` from the derived image `deploy/derived-image/Dockerfile` with `deploy/compose.e2e.yml`. Signing keys, trust policies, the test gateway's key and the HTTPS test CA are generated at test time (JDK `KeyPairGenerator`, `keytool`); the end-to-end fixtures (`src/test/resources/fixtures/e2e/`) are a valid base and seven variants, each rebuilt from the base in `E2eFixturesTest`;
  - a performance test with a synthetic dataset generator: a scaled-down run (about 100,000 links) in every `verify`, the full design target as a manual workflow (PROJ-10);
  - small synthetic GML fixtures in `src/test/resources/fixtures/`, each changing exactly one thing.
- **Quality** (all in `./mvnw -B verify`):
  - Spotless with google-java-format (same version as off-engine) and sortPom;
  - Error Prone + NullAway (JSpecify mode);
  - `-Xlint:all -Werror`;
  - JaCoCo ≥ 90 % line and ≥ 85 % branch for the module;
  - javadoc with doclint;
  - forbidden-apis on the main classes: no `java.net`, sockets, `HttpClient`, `ProcessBuilder`, `ProcessHandle` or `Runtime.exec` (`src/build/forbidden-apis.txt`); test code may start `ofe`;
  - enforcer: Java ≥ 21, Maven ≥ 3.9, `.java-version` equals `maven.compiler.release`, dependency convergence, OFF artifacts only as released versions;
  - reproducible JARs (`project.build.outputTimestamp`), checked by building twice (`.github/scripts/check-reproducible`, outside `verify`);
  - actionlint for the project-owned workflows and shellcheck for `.github/scripts` (outside `verify`).
- **Package manager / build:** Maven via the Maven Wrapper (`./mvnw`, Maven 3.10.2), versions of all libraries and plugins as properties in `pom.xml`. `.java-version` (`21`) tells CI which JDK to set up.
- **Packaging:** the main artifact is the shaded plug-in JAR (PROJ-3): own classes, definition documents, the plug-in manifest, the service file, relocated libraries if a feature adds one (none today), `META-INF/LICENSE` and `META-INF/NOTICE`; no `provided` classes. Built reproducibly.
- **Dependency updates:** Dependabot (Maven, GitHub Actions), weekly (PROJ-2).
- **Hosting:** none (`docs/operations.md`). Delivered on GitHub Releases (plug-in JAR, artifacts archive, the four definitions, the SBOM, `SHA256SUMS`, build provenance attestations for each) and Maven Central (JAR, sources, javadoc, CycloneDX SBOM, POM, each GPG-signed), released with PROJ-12.
- **Release (PROJ-12):** on the release component `java-release` of factory-pipelines **v0.4.2**. `.github/workflows/release.yml` calls its two stages (`java-release-build.yml`, `java-release-publish.yml`, both `@v0.4.2`) with this repository's gates between them (service path with Docker; the full performance run in both layouts, not on pull requests; each on a JAR with the staged SHA-256) and a notes job after them; secrets go by name to the publish stage only. Configuration in `.factory/release.json` (checked by `release-config` against the schema of the same version); own scripts in `scripts/release/` (`prepare`, `check-ofe-pin`, `assets`, `set-version`, `check-plugin-jar`, `release_tn.py`, tested by `release-scripts`). The POM profile `release` builds sources, javadoc and the CycloneDX SBOM; signing and the upload are the component's. A tag `vX.Y.Z` on `main` is a release, `vX.Y.Z-rc.N` a rehearsal; pull requests on the release files and "Run workflow" are dry runs. Runbook: `docs/operations.md`, section 10, "Release".
- **Publishing to the OFC (PROJ-13):** each release's definition documents go to the OFF Catalogue (OFC) of the pinned version **0.1.1** (`ofc.version` in `pom.xml`, the only pin), through `.github/workflows/ofc-publish.yml` ("Publish to the OFC", called by `release.yml` after the notes job, or by hand on a release tag) and `scripts/release/ofc_publish.py` (Python standard library only; HTTPS only, no redirects; look-up without the token, the token only for `GET v1/publisher` and `POST v1/definitions`). Tested in every `verify` against a stand-in OFC (`…tn.ofc`, test code) whose requests and answers are checked against the verbatim copy `src/test/resources/ofc/openapi-<version>.yaml` with Jackson YAML and the JSON Schema validator already on the test class path, and in the CI job `Service path (Docker)` against the OFC image (`OfcPublishIT`, `src/test/resources/ofc/compose.yml`). Runbook: `docs/operations.md`, section 10, "Publishing to the OFC".
- **License:** Apache License 2.0; vendored third-party schemas and codelists keep their own terms (`NOTICE`).
- **Stack packs:** none (no Java pack exists in the factory). The key conventions are below.

## Conventions

**Coordinates and packages**
- `org.open-fitness-framework:off-checks-inspire-tn`, version `0.1.0-SNAPSHOT` until the first release (0.1.0). The version is written only in `pom.xml`: the plug-in manifest (`${project.version}`, the only filtered resource) and `InspireTnChecksInfo` (generated from `src/main/java-templates/` by `templating-maven-plugin`) take it at build time, `Implementation-Version` comes from the JAR plugin (PROJ-12).
- No JPMS module (the OFE loads plug-ins from the class path); the JAR manifest declares `Automatic-Module-Name: org.openfitnessframework.off.checks.inspire.tn`.
- Base package `org.openfitnessframework.off.checks.inspire.tn`, one subpackage per concern:
  - `…tn.gml`: shared GML reading (hardened StAX, snapshot file iteration, the lean resolution index, reference parsing), used by the codelist, reference and topology checks; the schema conformity check reuses its file selection, file outcomes, hardening, limits and reading-problem codes (PROJ-4). Reference resolution and link–node geometry read the files in two passes (PROJ-14): the first (`GmlReader.read`) gives file outcomes, reading problems and the lean index; the second (`GmlReader.stream`, or the `GeometryReader` for links) hands on objects, identifiers, references and void properties while it reads, and nothing of them is kept;
  - `…tn.schema`, `…tn.codelist`, `…tn.reference`, `…tn.topology`: one check each, the public `Check` class at the package root;
  - implementation in `.internal` subpackages; only the `Check` classes and what their Javadoc needs are public API.

**Layout**
```
pom.xml                                         build, versions, quality gates, shading
src/main/java/…/inspire/tn/                     checks and shared GML code
src/main/java-templates/…/InspireTnChecksInfo.java    the plug-in version, generated from pom.xml (PROJ-12)
src/main/resources/META-INF/ofe/plugin-manifest.json   plug-in manifest (PROJ-19 format v1)
src/main/resources/META-INF/services/…spi.Check        service file
src/main/resources/definitions/                 the AssertionDefinition documents, at the manifest's paths
src/build/forbidden-apis.txt                    no network, no processes
src/build/released-definitions.json             the definitions release preparations recorded (PROJ-12)
src/test/java/…                                 unit, integration (off-engine-core) and *IT end-to-end tests
src/test/resources/fixtures/                    synthetic TN Road datasets
src/test/sample/                                sample plug-in of the tests (library, checks, definitions); built into a JAR at test time, never on the test class path
artifacts/                                      pinned artifacts with artifacts.json (OFE format): schema bundle, codelist snapshots, example profile
deploy/derived-image/Dockerfile                 the released OFE image plus this plug-in and artifacts/ (PROJ-9)
deploy/compose.e2e.yml                          `ofe serve` and `ofe runner` from the derived image, the service path of the end-to-end tests
deploy/compose.yml                              operator example: `ofe serve` and `ofe runner` from the released OFE image, read-only plug-in and artifact mounts, allowlist, signing key as a Compose secret (PROJ-11)
NOTICE                                          sources and terms of the vendored third-party files
```

**Rules**
- The plug-in produces evidence and never decides fitness: no thresholds, no "fit"/"unfit" anywhere.
- Each check implements exactly the definitions it declares; the manifest, the service file and the classes always agree (a test checks it, as `ofe checks list --verify` does).
- Every definition document is pinned by its digest in a test. From the first release on, changing a released definition's bytes is a new definition version, and a test against the record of released definitions (`src/build/released-definitions.json`, `ReleasedDefinitionsIT`) enforces it (PROJ-12); before it, a definition may still change under the same version (PROJ-14). The record grows only through `scripts/release/prepare`; removing a recorded definition needs its id under `### Removed` in `CHANGELOG.md`.
- Generic definitions (schema conformity, codelist conformance, reference resolution) contain nothing INSPIRE-specific; INSPIRE comes in only through parameters and pinned artifacts.
- Constructors and metadata methods are cheap and side-effect free; expensive setup (compiling the schema set, loading codelists) happens inside `execute`, keyed by the pinned artifact.
- Checks are thread-safe, keep no global mutable state, use no network and start no processes, respect the deadline and thread interruption, and write only into their output directory.
- Streaming in bounded memory: no check builds a document tree of the data. The lean resolution index (PROJ-14) keeps no strings, positions, enclosing objects, references or void properties: per distinct valid `gml:id` the first 128 bits of the SHA-256 of its UTF-8 bytes (collision-resistant, so that no snapshot can make two values match on purpose), the number and element name of its first object and two flags (several in its first file, also in other files); per further (file, id) of an id in several files the same with a per-file key; per distinct identifier value its hash, first object, element name and a "several objects" flag. Entries are 24 bytes in paged columns, found through a paged open-addressing table of entry numbers (linear probing, grows by half at three quarters full, rebuilt from the entries). False matches are accepted with a probability below 10⁻²⁰ (stated in the two definitions). Link–node geometry keeps only the node points (object number, coordinates, CRS, problem, position as written) from the first pass. Budgets in every `verify` (`ResolutionBudgetTest`): 64 MiB per check with PROJ-10's statements, 96 MiB for the worst-case reference statement, at 100,000 links; design target: 0.4 GiB and 0.6 GiB.
- Vendored third-party files in `artifacts/` are never modified; each group has its source, terms and retrieval date in `NOTICE`.
- No attribute values, element text or record contents in evidence, exception messages or test output.
- Spec ambiguities become issues on the specification repository; SPI gaps become issues in off-engine.

## Commands

Defined in `.factory/setup.json`: `install` and `checks` (`format`, `build` = `./mvnw -B verify`, `workflows` = `.github/scripts/actionlint` with pinned actionlint and shellcheck, `reproducible` = `.github/scripts/check-reproducible`, `dockerfile` = `.github/scripts/hadolint` with pinned hadolint, PROJ-9; `release-config` = `.github/scripts/release-config` and `release-scripts` = the Python tests of `scripts/release`, PROJ-12). CI (`.github/workflows/ci.yml`) runs exactly these checks on Java 21 and 25 through `.github/scripts/run-checks`, plus the service path of the end-to-end tests in its own job `Service path (Docker)` (PROJ-9). `dev` is not used and `preview` is `false` (no service).
