# Design System: Definitions, Evidence and API Guide

> Decided with `/init` on 2026-12-07. off-checks-inspire-tn has no graphical UI. Its "design" is what profile authors, operators and plug-in authors see: the definitions and their parameters, the evidence, the plug-in manifest, the Java surface and the README. The reference is off-engine's `docs/design-system.md`; this guide adds the rules for a check plug-in. The factory follows it for every definition, check and piece of evidence.

## Principles

1. **Strict and explicit.** Every rule of a definition is enforced, and every finding is reported with a code and a location. Nothing is fixed up silently.
2. **Same input, same bytes.** Results and evidence are deterministic, independent of file order, thread scheduling, locale or platform.
3. **The specification is the vocabulary.** OFF 0.3 names for definitions, results and limitations; INSPIRE and GML names for what is checked. No synonyms, no abbreviations of our own.
4. **Small surface.** Only the `Check` classes are public; everything else is in `.internal` packages.
5. **Evidence, never verdicts.** Tests report EARL outcomes, measurements report values. Nothing says "fit", "unfit", "compliant" or "INSPIRE valid".
6. **Generic definitions stay generic.** Schema conformity, codelist conformance and reference resolution say nothing about INSPIRE; INSPIRE comes in only through parameters and pinned artifacts. Only the topology definition is specific to transport networks.
7. **Nothing is fetched.** Only pinned artifacts count. Schema locations, codelist URIs and external references in the data are never resolved over the network.

## Ids and versions

- Definitions: `https://open-fitness-framework.org/defs/<name>/<major>.<minor>`; generic names without a domain prefix (proposed: `xml-schema-conformity`, `codelist-conformance`, `xml-reference-resolution`), TN-specific names under `inspire-tn/` (proposed: `inspire-tn/link-node-geometry`). The names are fixed in each feature's `/write-spec`.
- Check ids: `https://open-fitness-framework.org/ofe/checks/<name>`, without a version, as off-engine's checks. The check's `version` is the plug-in version.
- A definition document's bytes never change once released: any change of meaning, parameters or evidence format is a new definition version, and a new major version when old reports would be read differently.

## Definition documents

- OFF 0.3 `AssertionDefinition` (§7.1): `specVersion`, `type`, `id`, `version`, `kind` (`test` or `measurement`), `name`, `assessedProperty`, `parameterSchema`, `interpretation`, and the members the specification requires for the kind.
- **`parameterSchema`:** JSON Schema 2020-12, `additionalProperties: false` at every level, every pinned input an `ArtifactRef` (`id`, `digest` with `algorithm: sha-256`), units explicit (for example a tolerance as value and unit), lists with a documented order or set semantics.
- **`interpretation`:** one text that states, in this order: the input (snapshot kinds, which files are read, encodings); what is counted and how; what counts as not assessable; how warnings, very many findings and validator limits are handled; the evidence file and its format; what the definition does **not** say.
- Stored as `src/main/resources/definitions/<name>-<major>.<minor>.json` (TN-specific: `inspire-tn-<name>-…`), formatted with two-space indentation, and listed with its `path` in the plug-in manifest.

## Parameters in a profile

- Profiles pass exactly the parameters the `parameterSchema` allows; an invalid parameter object is rejected by the OFE before the check runs.
- Pinned artifacts are named only by `ArtifactRef`; the check reads them only through `CheckContext.artifact(ref)`.

## Results

- **Tests:** EARL outcome `earl:passed` or `earl:failed` for what was assessable; a check that cannot do its job (missing artifact, unreadable snapshot, deadline) reports `earl:cantTell` with the SPI's error handling, never `earl:failed`.
- **Measurements:** the value with its numerator and denominator (for example valid coded values / all coded values), never a threshold.
- **Not assessable:** objects a check cannot judge (for example links with unresolved node references in the topology check) are counted and reported as limitations, never as failures.

## Evidence

- One JSON evidence file per check and statement (`application/json`, role `LOG`), as off-engine's schema conformity check does.
- Members: the definition id, the counts (assessed, failed, not assessable, totals per code) and a list of findings.
- **A finding** has a stable `code` (`UPPER_SNAKE_CASE`, documented in the definition's `interpretation`), the snapshot-relative `file`, `line` and `column` where known, the `gmlId` where there is one, and measured numbers where they apply (for example `distance` with its unit). Never element text, attribute values or the content of a referenced object.
- Findings are sorted by file, line, column and code. The number of listed findings is capped at a value stated in the definition; the totals per code are always exact.
- Paths use `/` and are relative to the snapshot root. Numbers are JSON numbers with a documented precision.

## Plug-in manifest and service file

- `META-INF/ofe/plugin-manifest.json` in format v1 (off-engine PROJ-19): `format`, then `checks` sorted by `id`, each with `id`, `version`, `definitions` (`definition`, `path`, `definitionPlugin`). Two-space indentation, a final newline.
- The service file lists the same checks, one class per line, sorted.

## Java surface

Follows off-engine's and off-core's API guide:
- Java `record`s for values, immutable; collections copied with `List.copyOf` / `Map.copyOf`, no `null` inside collections.
- Optional values are `@Nullable` (JSpecify), every package `@NullMarked`; no `Optional` in record components.
- Codes of our own are `UPPER_SNAKE_CASE` in one enum per check and documented.
- Every public type and method has Javadoc with its contract and the specification section (`@see` "OFF 0.3 §7.1"); messages and Javadoc in English.
- Input problems become findings or violations, never exceptions with data in their message; exception messages never contain element text, attribute values or file contents.

## README (template guide)

The README is the guide for plug-in authors and operators, in this order:
1. What the plug-in checks and what it does not say.
2. Layout of the repository.
3. Build: `./mvnw -B verify`, the shaded JAR, relocation.
4. Manifest and digests: the plug-in manifest, the service file, the definition digest tests.
5. Tests: unit, integration through `off-engine-core`, end-to-end with the `ofe` JAR, performance.
6. Installing in an OFE: CLI, `ofe serve` with the check runner (plug-in and artifact directories mounted read-only into both containers, identical bytes), derived image.
7. Trust: what runs where, with and without PROJ-19.
8. Measured limits.
9. How to replace the checks with your own.
10. Third-party files and their terms (`NOTICE`).
