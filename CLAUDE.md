# Project Map

This project runs through the **Software Factory**. off-checks-inspire-tn is a Java check plug-in for the OFF Engine (OFE) that assesses INSPIRE Transport Networks Road datasets in GML 3.2.1, and the reference template for OFE check plug-ins. It is delivered as a plug-in JAR (GitHub Releases, Maven Central) and is not deployed from this repo.

## Workflow
1. `/init`: once at the start (done). Briefing → vision (`docs/PRD.md`), stack (`docs/stack.md`), definitions and evidence guide (`docs/design-system.md`), operations (`docs/operations.md`), feature map (`features/INDEX.md`), skeleton.
2. `/write-spec PROJ-X`: write the spec for a feature in an interview → `features/PROJ-X-name/spec.md`. The spec is the contract.
3. `/to-factory PROJ-X`: hand over to the factory. The factory builds, tests and opens a pull request. One feature at a time.
4. Review and merge the pull request (rebase merges only).

## Where things are
- `docs/briefing.md`: starting point and scope
- `docs/PRD.md`: vision, goals, constraints
- `docs/stack.md`: technical decisions and conventions (binding for the factory)
- `docs/design-system.md`: definitions, parameters, evidence, plug-in manifest, Java surface, README
- `docs/operations.md`: not deployed as a service; release secrets, additional requirements, deviations, runbooks
- `features/`: feature map and per feature `spec.md` (you), `design.md` + `qa-report.md` (factory)
- `.factory/setup.json`: how to install and check; `.factory/Dockerfile`: adds the JDK to the factory job image
- OFE (check SPI, plug-in manifest of PROJ-19): https://github.com/open-fitness-framework/off-engine; specification: https://github.com/open-fitness-framework/off-specification (tracks `0.3-draft`); shared library: https://github.com/open-fitness-framework/off-core

## Rules
- Spec first, then implementation. No feature without `spec.md`.
- `./mvnw -B verify` must be green (format, Error Prone + NullAway, forbidden-apis, tests, coverage, javadoc).
- The plug-in produces evidence and never decides fitness. Checks use no network and start no processes; nothing is fetched at check time.
- Plug-in manifest, service file and classes always agree; definition documents and vendored artifacts never change once pinned.
- No attribute values or element text in evidence, logs or exception messages. Spec ambiguities become issues on the specification repo, SPI gaps issues on off-engine.
- Commits: `type(PROJ-X): description`, in English.
