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
- Settings that change only the evidence (the caps of the evidence rule) belong in the statement's check configuration, not in the parameters.
- Numbers: OFF 0.3 §4.1 allows only integers as JSON numbers in parameters. A fractional quantity is an OFF decimal string (e.g. `"0.5"`: digits with an optional fractional part, no sign, exponent or leading zeros), compared as an exact decimal, with its unit stated in the definition; one notation per quantity, so that equivalent profiles have identical bytes (decided on PROJ-8, issue #24).

## Results

- **Tests:** EARL outcome `earl:passed` or `earl:failed` for what was assessable, `earl:inapplicable` when there is nothing to assess. A check that cannot do its job reports `earl:cantTell`, never `earl:failed`.
- **Measurements:** `executionStatus` `completed` with the value and its numerator and denominator (for example valid coded values / all coded values), never a threshold; `inapplicable` without a value when there is nothing to measure.
- **Why a check cannot tell** (decided 2026-12-07 on PROJ-5, issue #14, for all checks). OFF 0.3 §6.3 allows only two reasons, so a check's own code never is the reason:
  - the check **could not run** (a pinned artifact is unavailable or unusable, the parameters break a rule the `parameterSchema` cannot express, the check configuration is invalid): `earl:cantTell` with reason `EXECUTION_ERROR`, or for a measurement `executionStatus` `error`;
  - the check **ran but could not decide** (input it had to read could not be assessed): `earl:cantTell` with reason `INCONCLUSIVE`, or for a measurement `executionStatus` `inconclusive`;
  - in both cases the check's own code (`UPPER_SNAKE_CASE`, e.g. `SCHEMA_BUNDLE_INVALID`, `FILE_NOT_ASSESSABLE`) is the record's single limitation line, exactly the code, as the OFE writes `CHECK_FAILED` and `CHECK_TIMEOUT`, and it is in the evidence. Neither case ever carries a value.
- **Not assessable:** objects a check cannot judge (for example links with unresolved node references in the topology check) are counted and reported as limitations, never as failures.

## Evidence

Decided with PROJ-5 (2026-12-07) for all four checks:

- One JSON evidence file per check and statement (`application/json`, role `LOG`), also when the check cannot tell (for example an unusable pinned artifact), so that the report says why.
- Members: the definition id; the pinned inputs used (`ArtifactRef`s and the parameters that select from them); the counts (assessed, failed, not assessable, totals, `groups`, `groupsOmitted`, `truncated`); one line per file where files matter (snapshot-relative path, outcome, counts); a `namespaces` map for the prefixes used in paths; and the groups of findings.
- **Findings are grouped.** Identical findings form one group, keyed by a stable code and the masked message. A group has the code (a check's own `UPPER_SNAKE_CASE` code, PROJ-4's reading-problem code, or a validator's constraint identifier such as `cvc-complex-type.2.4.a`), the masked message, the exact number of occurrences, the number of files it occurs in, and its listed occurrences. Groups are listed in the order of their first occurrence (file, line, column).
- **An occurrence** has the snapshot-relative `file`, `line` and `column` where known, a `path`, and measured numbers where they apply (for example `distance` with its unit). The path starts at the nearest enclosing element with a valid `gml:id` (`<prefix:name>[@gml:id='<id>']`) and names the elements down to the one concerned, with a 1-based position index only where siblings of the same name exist; without such an element it is positional from the root. Prefixes are those of the document. The path survives reordered members, reformatting and added members, where line and column do not.
- **Messages are English and masked.** Every value taken from the data (element text, attribute value) is replaced by `{value}`; element, attribute and type names and values from the pinned artifacts (schema facets, codelist entries) stay. Messages do not depend on the JVM's locale. A check's spec may name further values that stay unmasked, with the reason.
- **Caps are check configuration, not parameters**, because they change only the evidence, never the outcome: `maxErrorGroups` (default 100) and `maxOccurrencesPerGroup` (default 100), integers from 1 to 10,000, the same names in every check. Groups beyond the cap are counted in `groupsOmitted`, occurrences beyond it only in their group's count; `truncated` says whether anything was left out; totals are always exact. Groups are kept in order of first occurrence so that memory stays bounded even for hostile data. An invalid check configuration gives `earl:cantTell` with `CHECK_CONFIGURATION_INVALID`. The definition states the defaults.
- Never element text, attribute values, an unmasked validator message, part of a pinned artifact or the content of a referenced object.
- Paths in `file` use `/` and are relative to the snapshot root. Numbers are JSON numbers with a documented precision. The same inputs and check configuration give identical evidence bytes.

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

The README is the guide for plug-in authors, operators and profile authors, with exactly these level-2 sections in this order, numbered as here (decided on PROJ-11; `ReadmeTest` checks the titles):
1. What the plug-in checks and what it does not say: the four checks, evidence and never fitness, no INSPIRE compliance, no other TN subthemes, nothing fetched.
2. Using the checks in a profile: the definitions (ids, versions, kinds, parameters), where their digests come from (the plug-in manifest and `ofe checks list --json`; never copied into the README), the pinned artifacts of `artifacts/artifacts.json` and `ArtifactRef`, the example profile with the fixture that breaks each requirement.
3. Layout of the repository, with the generic packages (`tn.gml`, `tn.evidence`) marked as reusable.
4. Build: `./mvnw -B verify` and its gates, the shaded JAR, relocation under `.shaded`, `provided` scope, reproducibility.
5. Manifest and digests: the plug-in manifest, the service file, the consistency test, the definition pins, why released definition bytes never change.
6. Tests: unit, integration through `off-engine-core`, end-to-end with the `ofe` JAR (including the README's commands), the service path in CI, the scaled budget tests, the performance job, and how to run each.
7. Installing in an OFE: minimum OFE version, a locally built JAR, the CLI path, `ofe serve` with the check runner through `deploy/compose.yml` (plug-in and artifact directories mounted read-only into both containers, identical bytes, plug-in allowlist from `ofe checks list`, signing key as a Compose secret), the derived image.
8. Trust: what runs where (CLI and `checks.runner=local`, the runner, OFE releases without PROJ-19), the allowlist, installing a JAR as a trust decision.
9. Measured limits: the design target, the figures exactly as in `docs/operations.md` section 13, the runner sizing, measured by the performance job in the runner layout (PROJ-15) with its figures exactly as in section 13 (or the note that they follow the first run on `main`), and what stays calculated.
10. Replacing the checks with your own: five steps from copying the repository to a first check from the sample plug-in.
11. Third-party files and their terms, as in `NOTICE`.

Rules:
- Commands are POSIX shell; one sentence points Windows users to WSL or Git Bash and `mvnw.cmd`.
- No definition digest in the README; ids and versions only. OFE versions and image tags equal the pinned `off-engine.version`.
- Runnable command blocks (the CLI path) are marked with the HTML comment `<!-- readme-test: run -->` on the line before a ```` ```sh ```` block, or `<!-- readme-test: run, exit <n> -->` for another expected exit code; the marker does not render on GitHub. Each block is self-contained (shell variables do not carry over; files do), runs from the root of a working copy and writes only below `target/local/`. `ReadmeCommandsIT` runs them in every `./mvnw -B verify`; build commands (`./mvnw …`) are never marked.
- Relative links and anchors must resolve (anchors as GitHub forms them), and every path, package and class section 10 names in inline code must exist; external links are not fetched.

The README's runnable commands, its links and the Compose example are tested, so a change to the README is not documentation-only.
