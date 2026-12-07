# PROJ-1: Conventions Check

**Status:** Planned
**Type:** Platform
**Created:** 2026-12-07

## Dependencies
- None

## Prerequisites (human)
- [ ] `docs/operations.md`, `docs/stack.md` and `.factory/setup.json` from `/init` reviewed and pushed to the default branch

## User Stories
- As the project owner I want the factory to compare the briefing, PRD, stack, skeleton and operations docs against the operations conventions so that gaps are found before CI is built.
- As the project owner I want open operations decisions as a question in the issue so that none of them are assumed silently.
- As an operator who installs the plug-in I want its runtime behaviour (no state, no network, no processes, what runs next to the signing key) documented completely so that I can decide whether to install it without reading the code.

## Out of Scope
- Building CI or release workflows (PROJ-2, PROJ-12)
- Changing code or the build
- Creating secrets or entering values (the human does that in GitHub)
- Service parts of the convention (deploys, health, backup, observability): the plug-in is recorded as "not deployed as a service"

## Acceptance Criteria
- [ ] AC-1: Given the repo, stack or PRD contain state (files written at runtime, caches holding data across calls, databases), when the check is complete, then each one is listed in `docs/operations.md` section 3, or the section states "none" with a reason. The decision "not deployed as a service" holds, or a contradiction is raised as a question.
- [ ] AC-2: Given the PRD, stack or code name external dependencies (network services, third-party APIs, schema or codelist URLs), when the check is complete, then each one is either absent from the runtime (nothing is fetched at check time) or raised as a finding, because checks must not use the network.
- [ ] AC-3: Given the briefing or PRD name operational requirements (no network and no processes, the PROJ-19 trust model, the OFE version, limits, data protection, third-party terms, Maven Central rules, reproducible builds, supply chain, spec tracking), when the check is complete, then each one is mapped to a decision in `docs/operations.md` under "Additional requirements".
- [ ] AC-4: Given a requirement contradicts "not deployed as a service" or a deviation in `docs/operations.md` section 9, when the check finds it, then the factory asks for the decision with options in the issue instead of making it itself.
- [ ] AC-5: Given the check is complete, when `factory-verify` runs, then every check in `.factory/setup.json` is green.
- [ ] AC-6: Given the check is complete, then `docs/operations.md` has every section filled in and no template placeholder or italic fill-in hint (`_…_`) is left. The location of the offline copy of the release signing key is named by reference to off-core's `docs/operations.md`; the key itself never appears.
- [ ] AC-7: Given the factory's PR, then it only changes `docs/operations.md`, `docs/stack.md`, `.factory/setup.json` and `features/INDEX.md`, no code and no build files, and the PR body lists every change with a reason.
- [ ] AC-8: Given the check finds no gap, then `docs/operations.md` still gets a section "Check by the factory" with the date, the result and the list of checked items (state, dependencies, requirements, deviations, secrets).

## Edge Cases
- EC-1: A decision only the human can make (e.g. the reuse terms of third-party files, the OFE version to support) → question in the issue, no assumption.
- EC-2: The repo contains a secret value (e.g. a committed private key that is not a marked test fixture) → report it in the PR as a finding without repeating the value, with the advice to rotate it.
- EC-3: The repo only contains the skeleton → check against briefing, PRD and `docs/stack.md`, and note in "Check by the factory" that there was no check code yet.
- EC-4: `docs/stack.md` and `.factory/setup.json` contradict each other (e.g. a check named in the stack is missing from `setup.json`) → align `setup.json` with the documented decision; ask if it is genuinely unclear.

## Technical Requirements (optional)
- Basis is the guide `conventions/README.md` of the Software Factory (in the job at `/factory/conventions/README.md`), read together with the deviations in `docs/operations.md` section 9.
- There is intentionally no `.factory/delivery.json` and no `delivery.yml` (deviation, see `docs/operations.md`).

## Open Questions
- [ ] _none_

## Product Decisions
- A first check by the factory in addition to the confirmation in `/init`: it finds gaps nobody saw during the interview (2026-12-07).
- Adapted to a check plug-in, as off-core's PROJ-1 was to a library: the checks against delivery configuration, health components and state entries are replaced by the checks above (2026-12-07).
