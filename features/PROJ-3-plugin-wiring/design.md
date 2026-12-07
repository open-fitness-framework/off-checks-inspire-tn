# Design: PROJ-3 Plug-in Wiring (Plug-in JAR, Manifest Consistency, Engine Harness)

**Spec:** [spec.md](spec.md)

## A) Components
```
pom.xml
+-- maven-shade-plugin (package)      the shaded plug-in JAR replaces the main artifact (AC-1);
|                                     relocation prepared for JTS (…tn.shaded.org.locationtech.jts),
|                                     filters drop module-info, META-INF/versions, signatures;
|                                     dependency-reduced POM written to target/
+-- maven-failsafe-plugin             *IT tests after `package`, against the packaged JAR (AC-24);
|                                     the main JAR is kept off the IT class path so that the engine
|                                     loads plug-in classes only from the plug-in directory
+-- test dependencies                 off-engine-core 0.1.0 (registry, assess), ASM (relocation of the
                                      sample's library at test time)

src/test/java/…/tn/plugin/            test support, reused by PROJ-5 to PROJ-8
+-- PluginJar                         reads a JAR: entries, bytes, MANIFEST.MF, service file, manifest
+-- JarContentRules                   AC-2 to AC-4: entry by entry, message names JAR and entry
+-- ManifestConsistency               AC-8 to AC-13: every rule has a name; findings name JAR, rule,
|                                     check and definition; loads the classes in their own class loader
+-- DefinitionPins                    AC-15: compares the manifest's ArtifactRefs with a committed list
+-- EngineHarness                     AC-16, AC-17, AC-23, EC-9: plug-in directory, registry,
|   +-- Snapshot / Statement / Artifacts   what a test states
|   +-- Assessed / RecordResult       records (outcome or value, details, limitations) and evidence
+-- SamplePlugin (builder)            builds the sample plug-in JAR and its broken variants at test
                                      time: compiles the sources, relocates the library, writes a
                                      reproducible JAR (fixed timestamps, sorted entries)

src/test/sample/                      sources of the sample plug-in (not on the test class path)
+-- library/…/textlib/                tiny "third-party" word library, relocated into the sample's
|                                     .shaded subpackage
+-- plugin/…/sample/                  two sample checks (https://example.org/ofe/checks/sample and
|                                     …/sample-misbehaving) and their definition documents
+-- broken/…                          nothing: broken variants are produced by the builder from a
                                      model of the sample (see C)

Tests
+-- surefire: JarContentRulesTest, ManifestConsistencyTest (one broken sample per rule, AC-14),
|             SamplePluginTest (relocation AC-5, reproducible sample JAR)
+-- failsafe: PluginJarIT (main JAR: content, MANIFEST.MF, dependency-reduced POM, consistency,
              pins; AC-1 to AC-4, AC-7, AC-15), EngineHarnessIT (sample through the engine:
              AC-16 to AC-22, EC-5, EC-6, EC-9)
```

## B) Data Model
No stored data. What the tests work with:

- **Plug-in JAR**: the main artifact `off-checks-inspire-tn-<version>.jar`; allowed entries are own classes, relocated libraries (`…tn.shaded`), `definitions/`, `META-INF/ofe/plugin-manifest.json`, the `Check` service file, `META-INF/LICENSE`, `META-INF/NOTICE`, `META-INF/MANIFEST.MF`, own `META-INF/maven/<groupId>/<artifactId>/` metadata and their directories.
- **Plug-in manifest** (PROJ-19 format v1): `format`, `checks` sorted by `id`; per check `id`, `version`, `definitions`; per definition `definition` (ArtifactRef), `path`, `definitionPlugin`.
- **Definition pin list**: a constant set of ArtifactRefs in `DefinitionPinsIT` (empty in this feature).
- **Sample model**: the sample's checks, versions, definitions (id, bytes, manifest path, path the class opens, plug-in flags), the service file lines and the manifest text. The good sample and every broken variant are this model with exactly one change; the builder turns a model into a JAR and into a generated `Catalog` class from which the sample checks answer `id()`, `version()`, `definitions()`, `openDefinition()` and `definitionPlugin()`.
- **Harness input**: snapshot (one file, or a directory plus the files the check may read), statements (definition ArtifactRef + parameters), artifacts (bytes with id; the harness writes `artifacts.json` in the OFE index format), optional check timeout.
- **Harness output**: per statement the record (outcome or execution status and value, details, limitations, evidence references) and the stored evidence files; the report payload bytes for AC-22.

## C) Technical Decisions
- **Shading with maven-shade-plugin in `package`**: the shaded JAR is the main artifact, the same file for GitHub Releases and Maven Central. `provided` dependencies are never bundled; filters remove `module-info.class`, `META-INF/versions/**`, signature files and foreign Maven metadata of bundled libraries; a JTS relocation is configured now so PROJ-8 only adds the dependency. Shade respects `project.build.outputTimestamp`, so `check-reproducible` stays green (AC-6).
- **Content rules as an allow-list**: every entry must match one of the allowed shapes; everything else fails with the JAR and the entry in the message. This catches every case of AC-3 and EC-7 without a separate deny-list.
- **Consistency in three steps**: (1) shape of the manifest (size, strict JSON with off-core, exact members, URIs, digests); if it is broken, the class-based rules are skipped because they would only repeat the problem; (2) paths, digests, definition documents (off-core `AssertionDefinition` and the engine's own definition check), sort order, plug-in version; (3) classes loaded from the JAR in their own class loader: service file and manifest one to one, `id`/`version`/`definitions`/`definitionPlugin` equal, no duplicate check id or definition, `openDefinition` returns the bytes at the manifest path. Every rule has a name (e.g. `PATH_FORM`, `DEFINITION_DIGEST`, `VERSION_MATCH`) used in messages and in the broken-sample tests.
- **Sample built at test time, not committed**: the spec forbids committed JARs. The builder compiles the library and the sample with the JDK compiler, relocates the library with ASM (the same technique the shade plug-in uses) into `org.example.ofe.sample.shaded`, and writes a JAR with fixed timestamps. The sample's sources live outside the test source root, so their classes are never on the test class path: otherwise the engine would load them from the class path instead of the plug-in JAR.
- **Generated `Catalog` for the sample**: the sample checks take their metadata from a class the builder generates from the model. That way each broken variant breaks exactly one rule (e.g. definition bytes changed but digests kept → only `DEFINITION_DIGEST`).
- **Harness = how an OFE runs a plug-in**: copy the JAR into a fresh plug-in directory, `CheckRegistry.load` without built-in checks (so only the JAR counts), refuse on any problem with the engine's codes and messages, require every manifest check to be registered with source "plug-in <jar>". Then `OffEngine.assess` with a P-256 key generated by the engine's `KeyStore` into a temporary folder, a fixed clock, fixed report ids, evidence on (temporary evidence store), artifact directory with `artifacts.json`, and the requested check timeout. The report is verified with off-core's `ReportVerifier` and the generated public key, and every record is checked with the registry's definitions (generic and `DefinitionPlugin` rules).
- **Harness tests as failsafe `*IT`**: they run after `package`; the plug-in JAR path and the version come from system properties set in the POM. A missing JAR fails with the path and "run `./mvnw verify` (phase `package` builds it)" (EC-9).
- **Main classes untouched**: forbidden-apis and the coverage gates keep applying to `src/main` only; the sample, its library and the harness are test code (AC-25).
- **`.gitattributes`** already keeps `src/main/resources/definitions/**` and `src/test/resources/fixtures/**` byte-exact; the sample's definitions under `src/test/sample/**` are added (EC-4).

## D) Dependencies
- `org.open-fitness-framework:off-engine-core` 0.1.0 (test): registry and `assess`, same version as `off-engine-spi`.
- `org.ow2.asm:asm-commons` (test): relocates the sample's library when the sample JAR is built.
- `maven-shade-plugin` and `maven-failsafe-plugin` (build): versions were already pinned as properties.

## E) Backend Needed?
No.

## F) Operations
- **New dependencies → health check:** none (no service)
- **New state → `state`:** none
- **New secrets (names only):** none; signing keys of the harness are generated at test time
- **Feature flag:** none

## Decision Log
- **Decision:** sample JAR built by a test-time builder with ASM relocation | **Alternative:** a second Maven module or shade execution for the sample | **Trade-off:** relocation of the sample is not done by the shade plug-in itself, but the repository stays one module and the broken variants come from the same builder (2026-12-07)
- **Decision:** registry loaded without built-in checks | **Alternative:** `CheckRegistry.load(dir)` with the class path's built-ins | **Trade-off:** differs from the CLI, which adds its own built-in checks, but the test sees exactly the plug-in's checks (2026-12-07)
- **Decision:** shape errors of the manifest stop the class-based rules | **Alternative:** run every rule always | **Trade-off:** a broken manifest shows fewer follow-up messages; each rule still has its own broken sample (2026-12-07)
