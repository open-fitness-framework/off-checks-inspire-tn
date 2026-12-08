# Product Requirements Document

> Decided with `/init` on 2026-12-07. Basis: `docs/briefing.md`.

## Vision

`off-checks-inspire-tn` is a check plug-in for the OFF Engine (OFE) that assesses INSPIRE Transport Networks Road datasets in GML 3.2.1 (application schema Road Transport Network 4.0). With it, an issuer can produce signed OFF fitness reports about the schema conformity, codelist use, reference integrity and link–node geometry of such a dataset. The plug-in produces evidence and never decides fitness: evaluators apply the thresholds of their fitness profiles.

The project is also the **reference template** for OFE check plug-ins: someone who wants to write their own checks copies this repository and replaces the checks, keeping the layout, the definitions, the pinned artifacts, the plug-in manifest, the tests, the packaging and the installation instructions.

## Target group

- **Issuers and assessment providers** (national mapping and road agencies, data publishers, validation services) who want to issue OFF reports about INSPIRE TN Road datasets. They need evidence a consumer can rely on without re-running the INSPIRE validator, and they cannot send national datasets to an external service.
- **Plug-in authors** who start their own checks from this repository. They need a small, complete, tested example of everything the OFE expects from a plug-in, including the plug-in manifest of off-engine PROJ-19.
- **Profile authors** who write fitness profiles for INSPIRE TN Road data. They need stable, versioned definitions and pinned artifacts (schema bundle, codelist snapshots) to refer to by digest.
- **Operators** who install the plug-in into an OFE, on the CLI or in `ofe serve` with the check runner. They need clear installation steps, documented limits and an honest statement of what the plug-in can do with their signing key.

## Core functions (roadmap)

The first version delivers four checks, each implementing one OFF `AssertionDefinition` written by this project: XML schema conformity against a pinned schema bundle, codelist conformance against pinned codelist snapshots, reference resolution across the files of a snapshot (including the link–node references), and the TN-specific link–node geometry topology check with a configurable tolerance. Three definitions are generic and get INSPIRE only through parameters and pinned artifacts; the topology definition is specific to transport networks. Around them come the pinned INSPIRE artifacts, an example fitness profile, fixtures, end-to-end tests with the released OFE, a performance test, the template documentation, releases to GitHub Releases and Maven Central, and publishing the definitions to the OFC. The feature list is in `features/INDEX.md`.

## Success criteria

- `ofe checks list --plugin-dir …` with OFE 0.2.0, the first release that contains PROJ-19, lists the four checks with their definitions and digests from the plug-in manifest, without running plug-in code, and `ofe checks list --verify` confirms that the classes match the manifest.
- `ofe assess` with the example profile on the valid fixture produces a report in which all four statements pass. Each broken fixture changes exactly the record it targets.
- The reports verify with `off-core`, and evaluating them with `off-core` against the example profile gives the expected decisions: FIT for the valid fixtures, NOT_FIT on exactly the broken requirement (PROJ-9).
- The same assessment runs through `ofe serve` and `ofe runner` with the plug-in and artifact directories mounted read-only, and gives the same records as the CLI.
- No check opens a network connection or starts a process: forbidden-apis rules in the build and a test without network.
- **Limits:** each check assesses the design target, 1 million road links with their nodes and network properties (about 5 GB of GML in up to 100 files), within the OFE's default deadline of 10 minutes on 2 CPUs and within a 2 GiB runner memory limit. A scaled-down run proves the scaling on every pull request; the full run is a manual workflow before each release. The README documents the measured figures.
- A plug-in author can build their own plug-in from the README and this repository alone.
- Every redistributed schema and codelist carries its source and terms in `NOTICE`, and the open terms (ISO 19139 schemas, INSPIRE codelists) are asked for; until they are confirmed, `NOTICE` and the release notes of every release that ships those files say that their terms are still being clarified (decided on PROJ-12).

## Constraints

- **Language and build:** Java, minimum version 21, tested on 21 and 25; Maven via the Maven Wrapper; the same quality gates as off-engine (`docs/stack.md`).
- **OFE version:** the plug-in targets OFE 0.2.0 (released 2026-12-08), the first OFE release that contains off-engine PROJ-19 (plug-in manifest v1), and later releases. Until PROJ-9 moves the pin, the build pins `off-engine-spi` and `off-engine-core` 0.1.0 from Maven Central, which already carry the unchanged `Check` SPI; the JAR ships the plug-in manifest from the start. The end-to-end tests (PROJ-9) switch the pin to 0.2.0, and the first release (PROJ-12) is built against it.
- **Dependencies:** released `off-engine-spi` and `off-core` from Maven Central in `provided` scope; no bundled runtime library (a later one is shaded and relocated); `off-engine-core` and the runnable `ofe` JAR for tests only.
- **Delivery:** the plug-in JAR, the artifacts archive, `SHA256SUMS` and build provenance attestations on GitHub Releases; the JAR with sources and javadoc on Maven Central (`org.open-fitness-framework:off-checks-inspire-tn`), signed with the OFF release signing subkey. Releases need an approval on the GitHub environment `release`.
- **License:** Apache 2.0. The vendored INSPIRE, OGC, ISO and W3C files keep their own terms and stay unmodified; `NOTICE` names source, terms and retrieval date for each group.
- **Data protection:** TN data is rarely personal data, but evidence follows the OFE's rule anyway: identifiers, positions, counts and measured numbers, never attribute values or element text. GDPR applies to whoever runs the OFE; the plug-in stores nothing outside the job.
- **Hosting:** none. The plug-in runs inside an OFE operated by someone else; this repository deploys nothing (`docs/operations.md`).
- **UI language(s):** none; the plug-in has no user interface. Definitions, evidence messages, Javadoc and the README are in English.
- **Trust:** installing a plug-in JAR is a trust decision. In OFE releases without PROJ-19 the OFE process runs plug-in code next to the signing key; with PROJ-19 and the check runner, plug-in code runs only in the runner. The README states this.
- **Factory runtime:** the factory job image ships Node and Python only; `.factory/Dockerfile` adds JDK 21.
- **Team and time:** one maintainer with the Software Factory; features go to the factory one at a time.

## Non-goals

- Other TN subthemes (rail, water, air, cable) and other INSPIRE themes.
- Metadata validation, network services, encodings other than GML (for example GeoPackage encodings of INSPIRE data).
- Full INSPIRE conformance testing or replacing the INSPIRE Reference Validator. The checks produce evidence for four aspects; they make no statement that a dataset "is INSPIRE compliant".
- Further topology rules (duplicate nodes, dangling links, connectivity of the whole network, planarity); these are later definitions.
- Deciding fitness or reading thresholds.
- Fetching anything at check time: schemas, codelists, external references.
- A published derived OFE image; the README shows how to build one.
- Changes to the OFE. Gaps in the SPI become issues in off-engine; ambiguities of OFF become issues in the specification repository.
