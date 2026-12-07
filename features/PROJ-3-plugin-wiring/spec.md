# PROJ-3: Plug-in Wiring: Plug-in JAR, Manifest Consistency and Engine Harness

**Status:** Planned
**Created:** 2026-12-07

## Dependencies
- PROJ-2 (CI): merged
- off-engine 0.1.0 from Maven Central: `off-engine-spi` (the `Check` SPI) and `off-engine-core` (registry and `assess`, test scope only)
- off-engine PROJ-19 (spec on off-engine `main`, `features/PROJ-19-plugin-isolation/spec.md`): source of the plug-in manifest format v1 and its rules. Its release is **not** needed here; PROJ-9 moves the pin to it.

## User Stories
- As a plug-in author who copies this repository, I want a build that produces a correctly shaded plug-in JAR and tells me precisely when the JAR, its plug-in manifest, its service file and its classes disagree, so that my JAR behaves the same with OFE 0.1.0, with the first OFE release that contains PROJ-19 and in every OFE mode.
- As the factory building PROJ-5 to PROJ-8, I want a harness that runs a check from the packaged JAR through the real engine with a few lines of test code, so that every check gets short and realistic integration tests.
- As an operator, I want the plug-in JAR to contain only the plug-in's own code, its resources and relocated libraries, so that it never clashes with the engine's own libraries.
- As a profile author, I want every definition document's `ArtifactRef` pinned in the tests, so that a definition never changes silently under the same id and digest.

## Out of Scope
- Real checks, their definitions and the `NOTICE` content (PROJ-5 to PROJ-8); GML reading (PROJ-4)
- End-to-end tests with the runnable `ofe` JAR, `ofe checks list --verify`, `ofe serve` with the runner (PROJ-9)
- Performance tests (PROJ-10)
- README and template documentation, including how to use the sample plug-in as a starting point (PROJ-11)
- Releasing, signing, Maven Central publishing (PROJ-12)
- A tool that generates the plug-in manifest: the manifest is a hand-written file, checked by the tests (PROJ-19 excludes generators too)
- `DefinitionPlugin`s: none of the planned checks supplies one; the consistency test still checks the `definitionPlugin` flag
- Changes to the OFE; gaps in the SPI or in PROJ-19 become issues on off-engine

## Acceptance Criteria

**Plug-in JAR**
- [ ] AC-1: Given `./mvnw -B verify`, when the module is packaged, then the main artifact `off-checks-inspire-tn-<version>.jar` is the plug-in JAR built by shading, and the POM published with it (the dependency-reduced POM) declares `off-core`, `off-engine-spi` and JSpecify as `provided` and no bundled library as a dependency.
- [ ] AC-2: Given a built plug-in JAR (the main JAR or the sample plug-in JAR), when the content test runs, then every entry is one of: classes under the plug-in's base package; relocated library classes under its `.shaded` subpackage; resources under `definitions/`; `META-INF/ofe/plugin-manifest.json`; `META-INF/services/org.openfitnessframework.off.engine.spi.Check`; `META-INF/LICENSE`; `META-INF/NOTICE`; `META-INF/MANIFEST.MF`; the plug-in's own Maven metadata under `META-INF/maven/`; and directory entries for these. Any other entry fails the test, and the message names the JAR and the entry.
- [ ] AC-3: Given the content test, then it fails in particular for: a class of a `provided` dependency (off-core, off-engine-spi, Jackson, JSpecify); a class of a bundled library outside the `.shaded` subpackage; `module-info.class`; an entry under `META-INF/versions/`; a service file other than the `Check` service file; a signature file (`META-INF/*.SF`, `*.RSA`, `*.DSA`, `*.EC`).
- [ ] AC-4: Given the plug-in JAR, then its `META-INF/MANIFEST.MF` has `Automatic-Module-Name: org.openfitnessframework.off.checks.inspire.tn` and `Implementation-Version` equal to the plug-in version.
- [ ] AC-5: Given the sample plug-in bundles a small third-party library, when its JAR is built, then that library's classes appear only under the sample's `.shaded` subpackage, and the sample check uses the library while it runs through the harness (AC-17), so relocation is proven before JTS arrives with PROJ-8.
- [ ] AC-6: Given the same commit is built twice, when the existing `reproducible` check runs, then the two plug-in JARs are byte-identical.
- [ ] AC-7: Given the state after this feature (no real check yet), then the main JAR contains no `Check` service file, no plug-in manifest and no definition, and the content test, the consistency test (AC-8 to AC-14) and the definition pin test (AC-15) all pass on it. Once a feature adds the first check with its manifest entry, these tests apply to it without changes to the tests themselves.

**Manifest consistency** (rules of PROJ-19 AC-2, AC-4, AC-7, EC-2, EC-4, EC-11, plus our own)
- [ ] AC-8: Given a plug-in JAR with a `Check` service file or a plug-in manifest, when the consistency test runs, then both exist, and `META-INF/ofe/plugin-manifest.json` is at most 1 MiB and is a JSON object with exactly the members `format` (equal to `https://open-fitness-framework.org/ofe/plugin-manifest/v1`) and `checks` (a non-empty array); each check has exactly `id` (an absolute URI), `version` (non-blank) and `definitions` (a non-empty array); each definition has exactly `definition` (an `ArtifactRef`: `id` and a SHA-256 `digest`), `path` and `definitionPlugin` (a boolean).
- [ ] AC-9: Given a manifest, then every `path` is relative, uses `/` as separator, has no `.` or `..` segment, lies under `definitions/` and names a file entry of the JAR (not a directory entry); the bytes of that entry match the definition's digest and form a valid `AssertionDefinition` according to off-core, whose `id` equals the definition's `id`.
- [ ] AC-10: Given the JAR's classes are loaded, then the service file and the manifest list the same checks, one to one; for each check, `id()`, `version()` and `definitions()` equal its manifest entry, and for each definition `definitionPlugin(ref)` supplies a plug-in exactly when the manifest says `true`. No definition is claimed by two checks, and no check id appears twice.
- [ ] AC-11: Given a check and one of its definitions, then `openDefinition(ref)` returns exactly the bytes stored at the manifest's `path`, so that OFE 0.1.0 (which reads `openDefinition`) and an OFE with PROJ-19 (which reads the path) see the same document.
- [ ] AC-12: Given the plug-in's checks, then every check's `version()` and its manifest `version` equal the plug-in version (the Maven project version).
- [ ] AC-13: Given the manifest and the service file, then the manifest lists its checks sorted by `id`, and the service file lists its classes sorted, one per line.
- [ ] AC-14: Given a sample plug-in JAR that breaks exactly one rule of AC-8 to AC-13, when the consistency test runs on it, then the test fails, and the message names the JAR, the rule, and the check id and definition where the rule concerns one. Every rule of AC-8 to AC-13 has such a broken sample.

**Definition pins**
- [ ] AC-15: Given the main JAR, when the definition pin test runs, then the set of definition `ArtifactRef`s in its manifest equals a list committed in the test sources; any definition added, removed or changed (id or digest) without updating that list fails the test and names the definition. In this feature the list is empty.

**Engine harness**
- [ ] AC-16: Given a plug-in JAR (the sample in this feature, the main JAR from PROJ-5 on), when the harness starts, then it copies the packaged JAR into a fresh plug-in directory, loads the registry through `off-engine-core` (same version as `off-engine-spi`), and fails the test with the engine's problem codes and messages if loading reports any problem; otherwise every check of the JAR's manifest is registered with the source "plug-in `<jar file name>`".
- [ ] AC-17: Given a snapshot (a single file, or a directory with the list of files the check may read), one or more statements (definition `ArtifactRef` and parameters), an artifact directory with its `artifacts.json` and optionally a check timeout, when a test runs an assessment through the harness, then the harness assesses through the engine's `assess` with a signing key generated at test time, a fixed clock and fixed ids, verifies the signed report with off-core (signature with the generated public key, record checks) and returns the record of each statement (outcome or value, details, limitations) and the stored evidence files.
- [ ] AC-18: Given the sample check and two small snapshots, one that meets the sample definition and one that does not, when both are assessed through the harness, then the records are `earl:passed` and `earl:failed`.
- [ ] AC-19: Given a statement whose parameters name an artifact `ArtifactRef` that is in the artifact directory, when the sample check runs through the harness, then it reads the artifact's bytes through `context.artifact(ref)`: with two artifacts of different content and the same snapshot, the records differ exactly as the sample definition states (for example `earl:passed` with one and `earl:failed` with the other).
- [ ] AC-20: Given a sample check that runs longer than the configured check timeout, when it is assessed through the harness, then the record is `earl:cantTell` with the limitation `CHECK_TIMEOUT`.
- [ ] AC-21: Given a statement whose definition has no registered check, when it is assessed through the harness, then the record is `earl:untested` with the limitation `NO_CHECK`.
- [ ] AC-22: Given the same snapshot, statements, artifacts and plug-in JAR, when they are assessed twice through the harness, then the two report payloads (the credential without the signature) are identical.
- [ ] AC-23: Given the sample plug-in's integration tests, then each test states only its snapshot, its statements, its artifacts and the expected records; registry loading, keys, clock, ids, the order and the report verification are done by the harness.

**Build**
- [ ] AC-24: Given `./mvnw -B verify` on Java 21 and on Java 25, then the content, consistency, pin and harness tests run in it (the harness after packaging, against the packaged JAR, never against `target/classes`), and every check in `.factory/setup.json` (`format`, `build`, `workflows`, `reproducible`) is green.
- [ ] AC-25: Given the main classes, then forbidden-apis and the coverage gates keep applying to them unchanged; the sample plug-in, its library and the harness are test code and never part of the main JAR.

## Edge Cases
- EC-1: A JAR with a plug-in manifest but no `Check` service file, or with a service file but no manifest → the consistency test fails (AC-8; PROJ-19 EC-11; a JAR without manifest is refused by an OFE with PROJ-19). Both cases have a broken sample (AC-14).
- EC-2: Two checks claim the same definition, or one check id appears twice → the consistency test fails (PROJ-19 EC-4, `DUPLICATE_CHECK`).
- EC-3: A manifest `path` names an existing directory entry, uses `\`, is absolute or contains `.`/`..` → the consistency test fails (PROJ-19 EC-2).
- EC-4: A definition document with CRLF line endings or a byte order mark → its digest covers the exact bytes; `.gitattributes` keeps `src/main/resources/definitions/**` and test fixtures byte-exact on every checkout, so a Windows checkout gives the same digests as Linux.
- EC-5: A check throws or returns `null` while running through the harness → the harness returns the engine's record (`earl:cantTell` with `CHECK_FAILED`) and does not hide it behind a test error.
- EC-6: The registry loads but a statement's definition digest differs from the registered one → the record is `earl:untested` with `NO_CHECK` (exact `ArtifactRef` matching), not a harness error.
- EC-7: A bundled library brings its own `META-INF/services` file or multi-release classes → the content test fails until the build excludes or relocates them.
- EC-8: The OFE pin moves to the first release with PROJ-19 (PROJ-9) and PROJ-19's final manifest format differs from what the consistency test enforces → the test is aligned in the PR that moves the pin; the PROJ-19 spec on off-engine decides.
- EC-9: The harness is run before the JAR is packaged (e.g. a single test from an IDE) → it fails with a message that names the missing JAR and the Maven phase that builds it.

## Technical Requirements (optional)
- `off-engine-core` in test scope at the same version as `off-engine-spi` (`off-engine.version`, 0.1.0).
- The sample plug-in, its definition, its library and the broken variants of AC-14 are built from test sources during the test run; no JAR is committed.
- Signing keys are generated at test time and never committed.
- Snapshots and artifacts of the harness tests come from test resources or are generated in the test; nothing is fetched over the network.
- The sample's ids live under `https://example.org/` (e.g. definition `https://example.org/defs/sample/…/1.0`, check `https://example.org/ofe/checks/sample`), so that they are never mistaken for OFF definitions.

## Open Questions
- [ ] _none_

## Product Decisions
- PROJ-3 delivers the wiring and the test support without a real check: the main JAR stays without checks until PROJ-5, and the wiring is proven with a test-only sample plug-in that never enters the main JAR. Pulling the first real check forward was rejected because it would mix the wiring with a check's own contract (2026-12-07).
- The consistency test enforces PROJ-19's manifest rules now, because OFE 0.1.0 does not read the manifest and the first OFE with PROJ-19 will refuse a JAR that breaks them (2026-12-07).
- `openDefinition` must return exactly the bytes at the manifest's `path`, so that OFE 0.1.0 and an OFE with PROJ-19 see the same definition (2026-12-07).
- Every check's version is the plug-in version; manifest and service file are sorted, as the design system says (2026-12-07).
- The plug-in JAR is the shaded main artifact, the same file on GitHub Releases and Maven Central; only own classes, own resources and relocated libraries are allowed, checked entry by entry, because the OFE's runnable JAR does not relocate its libraries (2026-12-07).
- The sample bundles a small library so that relocation is proven before JTS arrives (2026-12-07).
- The harness loads the packaged JAR from a plug-in directory and runs a full, signed `assess`, because that is how an OFE uses the plug-in; unit tests may still call a check directly with a `CheckContext` (2026-12-07).
- Definition `ArtifactRef`s are pinned in a list in the test sources, so that changing a definition needs a visible change in three places: the code, the manifest and the pin list (2026-12-07).
