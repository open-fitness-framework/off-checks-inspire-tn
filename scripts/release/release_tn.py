#!/usr/bin/env python3
"""What the release of off-checks-inspire-tn adds to the release component of factory-pipelines (PROJ-12).

The component (java-release v0.4.2) builds, stages, signs, publishes and creates the GitHub Release.
This module holds the steps that are specific to this repository, one sub-command each:

  prepare-check VERSION [--date D]  before the component's preparation: our two steps can run
  prepare-finish VERSION            after it: README VERSION= lines, record of released definitions
  check-ofe-pin                     own check of the build stage: the OFE pin is a release >= 0.2.0
  set-version VERSION               the component's POM version change, for the gates' rebuild
  check-plugin-jar VERSION STAGING  the gate's JAR has the SHA-256 of the staged JAR
  assets VERSION OUT                the release files: JAR, artifacts archive, definitions, SBOM and
                                    the pack descriptor for off-deploy
  notes-section ...                 this repository's section of the release notes
  replace-section BODY SECTION      the release notes with exactly one such section
  check-readme FILES VERSION        the file names the README shows are the release's files

Python standard library only. Messages go to stderr; a failure exits 1 with "::error::" in GitHub
Actions. No attribute values or element text of any dataset are read or written here.
"""

from __future__ import annotations

import argparse
import datetime
import gzip
import hashlib
import io
import json
import os
import re
import shutil
import sys
import tarfile
import urllib.error
import urllib.request
import zipfile
from pathlib import Path
from typing import Callable

NAME = "off-checks-inspire-tn"
OWNER = "open-fitness-framework"
GROUP_PATH = "org/open-fitness-framework"
MANIFEST = "META-INF/ofe/plugin-manifest.json"
RECORD = Path("src/build/released-definitions.json")
# The check pack descriptor off-deploy reads (off-deploy, docs/check-packs.md, format version 1)
DESCRIPTOR = "off-deploy-pack.json"
# The profiles off-deploy publishes to an operator's OFC, as paths in artifacts/. Listed one by one:
# a profile that is only an example or a draft must not be published by being added to artifacts/.
PACK_PROFILES = ("profiles/inspire-tn-road-routing-1.json",)
MIN_OFE = (0, 2, 0)
RELEASE = re.compile(r"(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)")
BUILD_VERSION = re.compile(r"(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)(-rc\.[1-9][0-9]*)?")
README_VERSION = re.compile(r"^(\s*)VERSION=\S*[ \t]*$", re.M)
SECTION_START = "<!-- off-checks-inspire-tn:details:start -->"
SECTION_END = "<!-- off-checks-inspire-tn:details:end -->"
NOT_CONFIRMED = "NOT YET CONFIRMED"


class Failure(Exception):
    """A step failed; the message says what to do."""


def info(message: str) -> None:
    print(message, file=sys.stderr)


def warn(message: str) -> None:
    prefix = "::warning::" if os.environ.get("GITHUB_ACTIONS") == "true" else "WARNING: "
    print(prefix + message, file=sys.stderr)


def sha256(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


# --- POM -------------------------------------------------------------------------------------------


def pom_project_version(pom_text: str) -> str:
    """The project's own <version>: the first one after </parent> or, without parent, after <artifactId>."""
    head = pom_text.split("<dependencies>", 1)[0].split("<properties>", 1)[0]
    head = re.sub(r"<parent>.*?</parent>", "", head, flags=re.S)
    match = re.search(r"<version>([^<]+)</version>", head)
    if match is None:
        raise Failure("pom.xml: no project <version>")
    return match.group(1).strip()


def pom_property(pom_text: str, name: str) -> str:
    match = re.search(rf"<{re.escape(name)}>([^<]*)</{re.escape(name)}>", pom_text)
    if match is None:
        raise Failure(f"pom.xml: no property <{name}>")
    return match.group(1).strip()


def set_version(root: Path, version: str) -> None:
    """The same change as the component's set-version: <version>OLD</version> replaced exactly once.

    The plug-in JAR carries pom.xml, so the gates' rebuild is byte-equal to the build stage's only
    if pom.xml is changed in exactly the same way.
    """
    if not BUILD_VERSION.fullmatch(version):
        raise Failure(f"'{version}' is neither X.Y.Z nor X.Y.Z-rc.N")
    pom = root / "pom.xml"
    text = pom.read_text(encoding="utf-8")
    old = pom_project_version(text)
    if old == version:
        info(f"pom.xml already has version {version}")
        return
    tag = f"<version>{old}</version>"
    if text.count(tag) != 1:
        raise Failure(f"pom.xml: expected {tag} exactly once, found it {text.count(tag)} times")
    pom.write_text(text.replace(tag, f"<version>{version}</version>"), encoding="utf-8", newline="")
    info(f"pom.xml: version {old} -> {version}")


# --- Own check: the OFE pin ------------------------------------------------------------------------


def central_has(url: str) -> bool:
    request = urllib.request.Request(url, method="HEAD", headers={"User-Agent": "release-check"})
    for attempt in range(3):
        try:
            with urllib.request.urlopen(request, timeout=30) as response:
                return response.status == 200
        except urllib.error.HTTPError as error:
            if error.code == 404:
                return False
            if attempt == 2:
                raise Failure(f"{url}: HTTP {error.code}") from error
        except urllib.error.URLError as error:
            if attempt == 2:
                raise Failure(f"{url}: {error.reason}") from error
    return False


def check_ofe_pin(root: Path, exists: Callable[[str], bool] = central_has) -> str:
    """off-engine.version is a released version that contains off-engine PROJ-19 (0.2.0 or later)."""
    version = pom_property((root / "pom.xml").read_text(encoding="utf-8"), "off-engine.version")
    match = RELEASE.fullmatch(version)
    if match is None:
        raise Failure(
            f"the OFE pin off-engine.version is '{version}', not a released version X.Y.Z; "
            "a release builds only against a released OFE"
        )
    if tuple(int(part) for part in match.groups()) < MIN_OFE:
        raise Failure(
            f"the OFE pin off-engine.version is {version}; the plug-in needs off-engine PROJ-19, "
            "released with OFE 0.2.0 (the minimum supported version)"
        )
    for artifact in ("off-engine-spi", "off-engine-core", "off-engine-cli"):
        url = f"https://repo.maven.apache.org/maven2/{GROUP_PATH}/{artifact}/{version}/{artifact}-{version}.pom"
        if not exists(url):
            raise Failure(f"the OFE pin {version} is not released: {artifact} {version} is not on Maven Central")
    info(f"OFE pin {version}: released on Maven Central, contains off-engine PROJ-19 (>= 0.2.0)")
    return version


# --- Gates: the JAR is the staged one --------------------------------------------------------------


def staged_jar(staging: Path, version: str) -> Path:
    path = staging / GROUP_PATH / NAME / version / f"{NAME}-{version}.jar"
    if path.is_file():
        return path
    found = sorted(staging.rglob(f"{NAME}-{version}.jar"))
    if len(found) != 1:
        raise Failure(f"{staging}: the staged plug-in JAR {NAME}-{version}.jar is missing")
    return found[0]


def check_plugin_jar(root: Path, version: str, staging: Path) -> str:
    built = root / "target" / f"{NAME}-{version}.jar"
    if not built.is_file():
        raise Failure(f"{built.relative_to(root)}: the gate built no plug-in JAR of version {version}")
    expected = sha256(staged_jar(staging, version).read_bytes())
    actual = sha256(built.read_bytes())
    if actual != expected:
        raise Failure(
            f"the gate tested a plug-in JAR with SHA-256 {actual}, but the build stage staged {expected}; "
            "nothing is published (the build is not reproducible, or the gate built another commit)"
        )
    info(f"plug-in JAR {built.name}: SHA-256 {actual}, the same as the staged JAR")
    return actual


# --- Release files ---------------------------------------------------------------------------------


def jar_definitions(jar: Path) -> dict[str, bytes]:
    """The definition documents of the JAR by file name, at the paths its plug-in manifest names."""
    with zipfile.ZipFile(jar) as archive:
        manifest = json.loads(archive.read(MANIFEST))
        found: dict[str, bytes] = {}
        for check in manifest["checks"]:
            for entry in check["definitions"]:
                path = entry["path"]
                found[path.rsplit("/", 1)[-1]] = archive.read(path)
    return found


def _timestamp(root: Path) -> int:
    value = pom_property((root / "pom.xml").read_text(encoding="utf-8"), "project.build.outputTimestamp")
    moment = datetime.datetime.strptime(value, "%Y-%m-%dT%H:%M:%SZ").replace(tzinfo=datetime.timezone.utc)
    return int(moment.timestamp())


def artifacts_archive(root: Path, version: str, out: Path) -> Path:
    """artifacts/ plus NOTICE and LICENSE under one top directory; the same bytes for the same input."""
    top = f"{NAME}-artifacts-{version}"
    mtime = _timestamp(root)
    members: list[tuple[str, Path | None]] = [(top, None)]
    source = root / "artifacts"
    for path in sorted(source.rglob("*"), key=lambda p: p.relative_to(source).as_posix()):
        members.append((f"{top}/{path.relative_to(source).as_posix()}", None if path.is_dir() else path))
    members += [(f"{top}/NOTICE", root / "NOTICE"), (f"{top}/LICENSE", root / "LICENSE")]
    buffer = io.BytesIO()
    with tarfile.open(fileobj=buffer, mode="w", format=tarfile.PAX_FORMAT) as tar:
        for name, path in members:
            entry = tarfile.TarInfo(name)
            entry.mtime = mtime
            entry.uid = entry.gid = 0
            entry.uname = entry.gname = ""
            if path is None:
                entry.type = tarfile.DIRTYPE
                entry.mode = 0o755
                tar.addfile(entry)
            else:
                data = path.read_bytes()
                entry.size = len(data)
                entry.mode = 0o644
                tar.addfile(entry, io.BytesIO(data))
    target = out / f"{top}.tar.gz"
    with open(target, "wb") as raw:
        with gzip.GzipFile(filename="", mode="wb", fileobj=raw, mtime=0, compresslevel=9) as gz:
            gz.write(buffer.getvalue())
    return target


def pack_descriptor(root: Path, version: str, definitions: list[str]) -> dict:
    """off-deploy-pack.json (AC-23): what `off-deploy pack install` finds in this release."""
    for name in PACK_PROFILES:
        path = root / "artifacts" / name
        try:
            profile = json.loads(path.read_text(encoding="utf-8"))
        except (OSError, ValueError) as error:
            raise Failure(f"artifacts/{name}: the pack descriptor lists it, but it is not readable: {error}") from error
        if not isinstance(profile, dict) or profile.get("type") != "FitnessProfile" or not profile.get("id"):
            raise Failure(f"artifacts/{name}: the pack descriptor lists it, but it is not a FitnessProfile with an id")
    archive = f"{NAME}-artifacts-{version}"
    return {
        "formatVersion": 1,
        "name": f"{OWNER}/{NAME}",
        "version": version,
        "minimumOfeVersion": minimum_ofe((root / "CHANGELOG.md").read_text(encoding="utf-8"), version),
        "plugin": f"{NAME}-{version}.jar",
        "artifacts": f"{archive}.tar.gz",
        "definitions": sorted(definitions),
        "profiles": [f"{archive}/{name}" for name in PACK_PROFILES],
    }


def assets(root: Path, version: str, out: Path) -> list[str]:
    """The files of AC-2 except SHA256SUMS, which the component adds."""
    out.mkdir(parents=True, exist_ok=True)
    jar = root / "target" / f"{NAME}-{version}.jar"
    if not jar.is_file():
        raise Failure(f"{jar.relative_to(root)}: missing after the build")
    staging = os.environ.get("RUNNER_TEMP")
    if staging and (Path(staging) / "staging").is_dir():
        staged = staged_jar(Path(staging) / "staging", version)
        if staged.read_bytes() != jar.read_bytes():
            raise Failure(f"{jar.name} differs from the JAR staged for Maven Central")
    shutil.copyfile(jar, out / jar.name)
    artifacts_archive(root, version, out)
    definitions = jar_definitions(jar)
    for name, data in sorted(definitions.items()):
        (out / name).write_bytes(data)
    descriptor = pack_descriptor(root, version, list(definitions))
    (out / DESCRIPTOR).write_text(json.dumps(descriptor, indent=2) + "\n", encoding="utf-8", newline="\n")
    sbom = root / "target" / f"{NAME}-{version}-cyclonedx.json"
    if not sbom.is_file():
        raise Failure(f"{sbom.relative_to(root)}: the SBOM is missing (central.stage with -Prelease writes it)")
    shutil.copyfile(sbom, out / sbom.name)
    names = sorted(p.name for p in out.iterdir() if p.is_file())
    info("release files: " + ", ".join(names))
    return names


# --- Release notes section -------------------------------------------------------------------------


def _supported_ofe_row(changelog: str, version: str) -> list[str]:
    """The cells of the version's row in CHANGELOG.md's "Supported OFE versions" table."""
    base = version.split("-", 1)[0]
    section = re.search(r"^## Supported OFE versions\s*$(.*?)(?=^## )", changelog, re.M | re.S)
    rows = []
    if section:
        for line in section.group(1).splitlines():
            cells = [c.strip() for c in line.strip().strip("|").split("|")]
            if len(cells) >= 3 and not set(cells[0]) <= set("-: "):
                rows.append(cells)
    for cells in rows[1:]:
        if re.match(rf"^{re.escape(base)}\b", cells[0]):
            return cells
    raise Failure(f"CHANGELOG.md: no row for {base} in the table \"Supported OFE versions\"")


def supported_ofe(changelog: str, version: str) -> str:
    """The version's supported OFE versions as a sentence for the release notes."""
    cells = _supported_ofe_row(changelog, version)
    minimum = re.sub(r"\*\*([^*]+)\*\*", r"\1", cells[1])
    return f"OFE {minimum}; tested with OFE {cells[2]}."


def minimum_ofe(changelog: str, version: str) -> str:
    """The minimum OFE version X.Y.Z, which the version's row starts with in bold."""
    cell = _supported_ofe_row(changelog, version)[1]
    match = re.match(rf"\*\*({RELEASE.pattern})\*\*", cell)
    if match is None:
        raise Failure(
            f"CHANGELOG.md: the minimum OFE in the row for {version} must start with a released version in bold, "
            f"such as **0.3.0**, but it is: {cell}"
        )
    return match.group(1)


def notice_unconfirmed(notice: str) -> list[str]:
    """Titles of the NOTICE groups whose terms are marked NOT YET CONFIRMED."""
    groups: list[str] = []
    title = None
    for line in notice.splitlines():
        heading = re.match(r"^(\d+)\.\s+(\S.*)$", line)
        if heading:
            title = f"{heading.group(2).strip()} (NOTICE, group {heading.group(1)})"
        elif title and re.match(r"^\s+Terms:\s+" + NOT_CONFIRMED, line):
            groups.append(title)
            title = None
    return groups


def _duration(seconds: object) -> str:
    if not isinstance(seconds, (int, float)) or seconds < 0:
        return "–"
    total = int(round(seconds))
    minutes, rest = divmod(total, 60)
    return f"{minutes} min {rest:02d} s" if minutes else f"{rest} s"


def _gib(value: object) -> str:
    if not isinstance(value, (int, float)) or value < 0:
        return "–"
    return f"{value / 1024 ** 3:.2f} GiB"


def _get(data: object, *path: str) -> object:
    for key in path:
        if not isinstance(data, dict):
            return None
        data = data.get(key)
    return data


# The labels of the performance summary (Report.java, PROJ-16 AC-7), quoted as they are (AC-9)
LIVE_HEAP_LABEL = "Peak live heap (what the checks keep alive)"
CONTAINER_PEAK_LABEL = "Container peak memory without page cache (includes the JVM's committed heap)"
RUNNER_LIVE_HEAP = "not measurable (fixed worker JVM)"
_MARKS = {"within": "✅ within", "over budget": "⚠️ over budget"}


def _live_heap(variant: dict) -> str:
    live = _get(variant, "liveHeap")
    if not isinstance(live, dict):
        return "–"
    peak = live.get("peakBytes")
    if not isinstance(peak, (int, float)) or peak < 0:
        return "not measured"
    mark = live.get("budget")
    mark = _MARKS.get(mark, mark) if isinstance(mark, str) and mark else ""
    return f"{_gib(peak)} {mark}".rstrip()


def performance_lines(results: dict | None, run_url: str, reason: str) -> list[str]:
    lines = ["### Performance at the design target", ""]
    if results is None:
        lines.append(f"Not measured in this run: {reason}.")
        return lines
    verdict = results.get("verdict", "?")
    lines += [
        f"This release's own performance run ({_get(results, 'run', 'size') or '?'} size, 2 CPUs and 2 GiB, "
        f"both layouts): **{verdict}**. [Run and full summary]({run_url}).",
        "",
    ]
    for variant in results.get("variants") or []:
        name = "Valid dataset" if variant.get("variant") == "valid" else "Defect variant"
        in_checks = _get(variant, "assessment", "checks") or []
        runner = _get(variant, "runnerLayout", "figures") or {}
        runner_checks = runner.get("checks") or [] if isinstance(runner, dict) else []
        lines += [f"**{name}**", "", "| Check | In-process | Runner layout |", "|---|---|---|"]
        count = max(len(in_checks), len(runner_checks))
        for index in range(count):
            a = in_checks[index] if index < len(in_checks) else {}
            b = runner_checks[index] if index < len(runner_checks) else {}
            title = b.get("title") or a.get("title") or f"check {index + 1}"
            lines.append(f"| {title} | {_duration(a.get('durationSeconds'))} | {_duration(b.get('durationSeconds'))} |")
        in_peak = _get(variant, "memory", "figures", "peakBytes")
        runner_peak = _get(runner, "memory", "peakBytes") if isinstance(runner, dict) else None
        lines += [
            f"| {LIVE_HEAP_LABEL} | {_live_heap(variant)} | {RUNNER_LIVE_HEAP} |",
            f"| {CONTAINER_PEAK_LABEL} | {_gib(in_peak)} | {_gib(runner_peak)} |",
            "",
        ]
    return lines


def _definition(name: str, data: bytes) -> dict | None:
    try:
        document = json.loads(data)
    except ValueError:
        return None
    if not isinstance(document, dict) or document.get("type") != "AssertionDefinition":
        return None
    return {"file": name, "id": document.get("id"), "version": document.get("version"), "sha256": sha256(data)}


def notes_section(
    files: Path, version: str, changelog: str, notice: str, results: dict | None, run_url: str, reason: str
) -> tuple[str, list[str]]:
    """The section (Markdown, with markers) and the NOTICE groups whose terms are not confirmed."""
    definitions = []
    for path in sorted(files.iterdir()):
        if path.is_file() and path.suffix == ".json":
            found = _definition(path.name, path.read_bytes())
            if found:
                definitions.append(found)
    if len(definitions) != 4:
        raise Failure(f"{files}: expected the four definitions, found {len(definitions)}")
    archive = files / f"{NAME}-artifacts-{version}.tar.gz"
    if not archive.is_file():
        raise Failure(f"{archive.name} is missing")
    with tarfile.open(archive, "r:gz") as tar:
        member = tar.extractfile(f"{NAME}-artifacts-{version}/artifacts.json")
        if member is None:
            raise Failure(f"{archive.name}: artifacts.json is missing")
        pinned = json.loads(member.read())["artifacts"]
    unconfirmed = notice_unconfirmed(notice)

    lines = [SECTION_START, "", f"## Plug-in details ({NAME} {version})", ""]
    lines += ["### Supported OFE versions", "", supported_ofe(changelog, version), ""]
    lines += [
        "### Definitions",
        "",
        "Pin them in a profile by id and digest; each is also attached as a separate file.",
        "",
        "| Definition | Version | SHA-256 |",
        "|---|---|---|",
    ]
    lines += [f"| `{d['id']}` | {d['version']} | `{d['sha256']}` |" for d in definitions]
    lines += [
        "",
        "### Pinned artifacts",
        "",
        f"In `{archive.name}`, listed in its `artifacts.json`.",
        "",
        "| Artifact | SHA-256 |",
        "|---|---|",
    ]
    lines += [f"| `{a['id']}` | `{a['digest']['value']}` |" for a in pinned]
    lines.append("")
    lines += performance_lines(results, run_url, reason)
    if unconfirmed:
        lines += ["", "### Third-party terms", ""]
        lines += [
            f"- The reuse terms of the {title} in the artifacts archive are still being clarified." for title in unconfirmed
        ]
    lines += ["", SECTION_END, ""]
    return "\n".join(lines), unconfirmed


def replace_section(body: str, section: str) -> str:
    """The body without any earlier section of ours, followed by exactly one section."""
    pattern = re.compile(re.escape(SECTION_START) + r".*?" + re.escape(SECTION_END) + r"\n?", re.S)
    kept = pattern.sub("", body).rstrip()
    return (kept + "\n\n" if kept else "") + section.strip() + "\n"


def readme_names(readme: str, version: str) -> list[str]:
    """Release file names the README shows, with $VERSION / ${VERSION} replaced."""
    names = set()
    for match in re.finditer(r"\b(" + NAME + r"(?:-artifacts)?-\$\{?VERSION\}?(?:-cyclonedx)?\.(?:jar|tar\.gz|json))", readme):
        names.add(re.sub(r"\$\{?VERSION\}?", version, match.group(1)))
    if "SHA256SUMS" in readme:
        names.add("SHA256SUMS")
    return sorted(names)


def check_readme(readme: str, files: list[str], version: str) -> list[str]:
    shown = readme_names(readme, version)
    if not shown:
        return ["README.md shows no release file names"]
    return [f"README.md shows {name}, which the release does not produce" for name in shown if name not in files]


# --- Preparation -----------------------------------------------------------------------------------


def read_record(root: Path) -> dict:
    path = root / RECORD
    try:
        record = json.loads(path.read_text(encoding="utf-8"))
    except (OSError, ValueError) as error:
        raise Failure(f"{RECORD}: not readable: {error}") from error
    if not isinstance(record, dict) or not isinstance(record.get("definitions"), list):
        raise Failure(f"{RECORD}: expected an object with a list \"definitions\"")
    return record


def source_definitions(root: Path) -> list[dict]:
    """The plug-in's definitions as the source manifest names them: id, version, digest of the bytes."""
    resources = root / "src" / "main" / "resources"
    manifest = json.loads((resources / MANIFEST).read_text(encoding="utf-8"))
    found = []
    for check in manifest["checks"]:
        for entry in check["definitions"]:
            data = (resources / entry["path"]).read_bytes()
            document = json.loads(data)
            found.append({
                "id": document["id"],
                "version": document["version"],
                "digest": {"algorithm": "sha-256", "value": sha256(data)},
            })
    return found


def prepare_check(root: Path, version: str) -> None:
    """Everything our steps need, before the component changes anything."""
    if not RELEASE.fullmatch(version):
        raise Failure(f"'{version}' is not a release version MAJOR.MINOR.PATCH (digits only, no leading zeros)")
    if not README_VERSION.search((root / "README.md").read_text(encoding="utf-8")):
        raise Failure("README.md has no VERSION= line to set")
    read_record(root)
    source_definitions(root)


def prepare_finish(root: Path, version: str) -> list[dict]:
    readme = root / "README.md"
    text = readme.read_text(encoding="utf-8")
    text, count = README_VERSION.subn(lambda m: f"{m.group(1)}VERSION={version}", text)
    readme.write_text(text, encoding="utf-8", newline="")
    info(f"README.md: {count} VERSION= line(s) set to {version}")
    record = read_record(root)
    known = {(d.get("id"), d.get("version")) for d in record["definitions"]}
    added = []
    for definition in source_definitions(root):
        if (definition["id"], definition["version"]) in known:
            continue
        entry = {**definition, "recordedBy": version}
        record["definitions"].append(entry)
        added.append(entry)
        info(f"{RECORD}: recorded {definition['id']} {definition['version']}")
    record["definitions"].sort(key=lambda d: (d["id"], d["version"]))
    (root / RECORD).write_text(json.dumps(record, indent=2) + "\n", encoding="utf-8", newline="\n")
    if not added:
        info(f"{RECORD}: every definition of the plug-in is recorded already")
    return added


# --- Command line ----------------------------------------------------------------------------------


def _root() -> Path:
    return Path(os.environ.get("RELEASE_PROJECT_DIR") or Path(__file__).resolve().parents[2])


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(prog="release_tn.py", description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    sub = parser.add_subparsers(dest="command", required=True)
    p = sub.add_parser("prepare-check")
    p.add_argument("version")
    p.add_argument("--date")
    sub.add_parser("prepare-finish").add_argument("version")
    sub.add_parser("check-ofe-pin")
    sub.add_parser("set-version").add_argument("version")
    p = sub.add_parser("check-plugin-jar")
    p.add_argument("version")
    p.add_argument("staging")
    p = sub.add_parser("assets")
    p.add_argument("version")
    p.add_argument("out")
    p = sub.add_parser("notes-section")
    p.add_argument("--version", required=True)
    p.add_argument("--files", required=True, help="the release files (the component's files artifact or the release)")
    p.add_argument("--performance", default="", help="directory with results.json of this run's performance gate")
    p.add_argument("--run-url", default="")
    p.add_argument("--no-performance-reason", default="this run had no performance gate")
    p.add_argument("--out", required=True)
    p = sub.add_parser("replace-section")
    p.add_argument("body")
    p.add_argument("section")
    p.add_argument("--out", required=True)
    p = sub.add_parser("check-readme")
    p.add_argument("files")
    p.add_argument("version")
    args = parser.parse_args(argv)
    root = _root()
    try:
        if args.command == "prepare-check":
            prepare_check(root, args.version)
        elif args.command == "prepare-finish":
            prepare_finish(root, args.version)
        elif args.command == "check-ofe-pin":
            check_ofe_pin(root)
        elif args.command == "set-version":
            set_version(root, args.version)
        elif args.command == "check-plugin-jar":
            check_plugin_jar(root, args.version, Path(args.staging))
        elif args.command == "assets":
            assets(root, args.version, Path(args.out))
        elif args.command == "notes-section":
            results = None
            if args.performance:
                path = Path(args.performance) / "results.json"
                if not path.is_file():
                    raise Failure(f"{path}: the performance gate's results are missing")
                results = json.loads(path.read_text(encoding="utf-8"))
            section, unconfirmed = notes_section(
                Path(args.files),
                args.version,
                (root / "CHANGELOG.md").read_text(encoding="utf-8"),
                (root / "NOTICE").read_text(encoding="utf-8"),
                results,
                args.run_url,
                args.no_performance_reason,
            )
            for title in unconfirmed:
                warn(f"NOTICE: the terms of the {title} are NOT YET CONFIRMED; the release notes say so")
            Path(args.out).write_text(section, encoding="utf-8")
        elif args.command == "replace-section":
            text = replace_section(
                Path(args.body).read_text(encoding="utf-8"), Path(args.section).read_text(encoding="utf-8")
            )
            Path(args.out).write_text(text, encoding="utf-8")
        elif args.command == "check-readme":
            names = sorted(p.name for p in Path(args.files).iterdir() if p.is_file()) + ["SHA256SUMS"]
            problems = check_readme((root / "README.md").read_text(encoding="utf-8"), names, args.version)
            if problems:
                raise Failure("; ".join(problems))
            info("README.md: every release file name it shows is produced by the release")
    except Failure as failure:
        prefix = "::error::" if os.environ.get("GITHUB_ACTIONS") == "true" else "ERROR: "
        print(prefix + str(failure), file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
