"""Tests of scripts/release/release_tn.py and scripts/release/prepare (PROJ-12).

Run: python3 -m unittest discover -s scripts/release/tests -t scripts/release/tests
Everything runs in temporary directories; nothing touches the network.
"""

from __future__ import annotations

import hashlib
import io
import json
import os
import subprocess
import sys
import tarfile
import tempfile
import unittest
import unittest.mock
import zipfile
from contextlib import redirect_stderr
from pathlib import Path

HERE = Path(__file__).resolve().parent
SCRIPTS = HERE.parent
REPO = SCRIPTS.parents[1]
sys.path.insert(0, str(SCRIPTS))

import release_tn  # noqa: E402

POM = """<?xml version="1.0" encoding="UTF-8"?>
<project>
  <groupId>org.open-fitness-framework</groupId>
  <artifactId>off-checks-inspire-tn</artifactId>
  <version>{version}</version>
  <properties>
    <project.build.outputTimestamp>2026-12-07T00:00:00Z</project.build.outputTimestamp>
    <off-engine.version>{ofe}</off-engine.version>
  </properties>
  <dependencies>
    <dependency><groupId>x</groupId><artifactId>y</artifactId><version>1.0</version></dependency>
  </dependencies>
</project>
"""

CHANGELOG = """# Changelog

## Supported OFE versions

| Plug-in | Minimum OFF Engine (OFE) | Tested with |
|---|---|---|
| 0.1.0 (unreleased) | **0.2.0**, the first OFE release with the plug-in manifest | 0.2.0 |

## [Unreleased]

### Added
- Something.
"""

NOTICE = """Header

-----
1. INSPIRE schemas
   Files:     a/**
   Terms:     CC BY 4.0

3. ISO 19139 schemas (gmd, gco)
   Files:     b/**
   Terms:     NOT YET CONFIRMED. Asked for.

5. INSPIRE registry codelists
   Files:     c/**
   Terms:     NOT YET CONFIRMED. Asked for.
"""


def definition(name: str, version: str = "1.0", extra: str = "") -> bytes:
    return json.dumps(
        {"type": "AssertionDefinition", "id": f"https://example.org/defs/{name}/{version}", "version": version, "x": extra},
        indent=2,
    ).encode()


NAMES = ["a-1.0.json", "b-1.0.json", "c-1.0.json", "d-1.0.json"]


def manifest(version: str = "${project.version}") -> dict:
    return {
        "format": "https://open-fitness-framework.org/ofe/plugin-manifest/v1",
        "checks": [
            {
                "id": f"https://example.org/checks/{n[0]}",
                "version": version,
                "definitions": [{"definition": {"id": "x"}, "path": f"definitions/{n}", "definitionPlugin": False}],
            }
            for n in NAMES
        ],
    }


class Project:
    """A minimal copy of the repository layout in a temporary directory."""

    def __init__(self, version: str = "0.1.0-SNAPSHOT", ofe: str = "0.2.0") -> None:
        self.tmp = tempfile.TemporaryDirectory()
        self.root = Path(self.tmp.name)
        (self.root / "pom.xml").write_text(POM.format(version=version, ofe=ofe), encoding="utf-8")
        (self.root / "CHANGELOG.md").write_text(CHANGELOG, encoding="utf-8")
        (self.root / "NOTICE").write_text(NOTICE, encoding="utf-8")
        (self.root / "LICENSE").write_text("Apache License\n", encoding="utf-8")
        (self.root / "README.md").write_text(
            "Install\n\n```sh\nVERSION=0.0.0\ncurl -fLO .../off-checks-inspire-tn-$VERSION.jar\n"
            "curl -fLO .../off-checks-inspire-tn-artifacts-${VERSION}.tar.gz\ncurl -fLO .../SHA256SUMS\n```\n\n"
            "   VERSION=0.0.0\n",
            encoding="utf-8",
        )
        resources = self.root / "src/main/resources"
        (resources / "META-INF/ofe").mkdir(parents=True)
        (resources / "META-INF/ofe/plugin-manifest.json").write_text(json.dumps(manifest()), encoding="utf-8")
        (resources / "definitions").mkdir()
        for name in NAMES:
            (resources / "definitions" / name).write_bytes(definition(name[0]))
        (self.root / "src/build").mkdir(parents=True)
        (self.root / "src/build/released-definitions.json").write_text('{\n  "definitions": []\n}\n', encoding="utf-8")
        (self.root / "artifacts/profiles").mkdir(parents=True)
        (self.root / "artifacts/artifacts.json").write_text(
            json.dumps({"artifacts": [{"id": "https://example.org/artifacts/s/1", "digest": {"algorithm": "sha-256", "value": "ab" * 32}, "path": "s.zip"}]}),
            encoding="utf-8",
        )
        (self.root / "artifacts/s.zip").write_bytes(b"zip")
        (self.root / "artifacts/profiles/inspire-tn-road-routing-1.json").write_text(
            json.dumps({"type": "FitnessProfile", "id": "https://example.org/profiles/r/1"}), encoding="utf-8"
        )
        (self.root / "artifacts/profiles/draft.json").write_text("{}", encoding="utf-8")

    def jar(self, version: str, *, change: bytes = b"") -> Path:
        target = self.root / "target"
        target.mkdir(exist_ok=True)
        path = target / f"off-checks-inspire-tn-{version}.jar"
        with zipfile.ZipFile(path, "w") as jar:
            jar.writestr("META-INF/ofe/plugin-manifest.json", json.dumps(manifest(version)))
            for name in NAMES:
                jar.writestr(f"definitions/{name}", definition(name[0]))
            jar.writestr("x.class", b"class" + change)
        (target / f"off-checks-inspire-tn-{version}-cyclonedx.json").write_text('{"bomFormat": "CycloneDX"}', encoding="utf-8")
        return path

    def close(self) -> None:
        self.tmp.cleanup()


def quiet(function, *args, **kwargs):
    with redirect_stderr(io.StringIO()):
        return function(*args, **kwargs)


class SetVersionTest(unittest.TestCase):
    def test_replaces_the_project_version_exactly_as_the_component_does(self) -> None:
        project = Project()
        self.addCleanup(project.close)
        quiet(release_tn.set_version, project.root, "0.1.0-rc.1")
        expected = POM.format(version="0.1.0-rc.1", ofe="0.2.0")
        self.assertEqual((project.root / "pom.xml").read_text(encoding="utf-8"), expected)

    def test_a_release_tag_has_the_version_already(self) -> None:
        project = Project(version="0.1.0")
        self.addCleanup(project.close)
        before = (project.root / "pom.xml").read_bytes()
        quiet(release_tn.set_version, project.root, "0.1.0")
        self.assertEqual((project.root / "pom.xml").read_bytes(), before)

    def test_refuses_other_version_forms(self) -> None:
        project = Project()
        self.addCleanup(project.close)
        with self.assertRaisesRegex(release_tn.Failure, "neither X.Y.Z nor X.Y.Z-rc.N"):
            release_tn.set_version(project.root, "0.1")


class OfePinTest(unittest.TestCase):
    def run_check(self, ofe: str, released: bool = True) -> str:
        project = Project(ofe=ofe)
        self.addCleanup(project.close)
        seen = []

        def exists(url: str) -> bool:
            seen.append(url)
            return released

        result = quiet(release_tn.check_ofe_pin, project.root, exists)
        self.assertTrue(all(ofe in url for url in seen))
        return result

    def test_accepts_a_released_version_from_0_2_0(self) -> None:
        self.assertEqual(self.run_check("0.2.0"), "0.2.0")
        self.assertEqual(self.run_check("1.10.3"), "1.10.3")

    def test_refuses_a_version_without_proj_19(self) -> None:
        with self.assertRaisesRegex(release_tn.Failure, "PROJ-19"):
            self.run_check("0.1.0")

    def test_refuses_a_pre_release_or_snapshot_pin(self) -> None:
        for pin in ("0.3.0-SNAPSHOT", "0.3.0-rc.1"):
            with self.assertRaisesRegex(release_tn.Failure, "not a released version"):
                self.run_check(pin)

    def test_refuses_a_version_that_is_not_on_central(self) -> None:
        with self.assertRaisesRegex(release_tn.Failure, "not on Maven Central"):
            self.run_check("0.9.0", released=False)


class PluginJarTest(unittest.TestCase):
    def test_the_same_bytes_pass_and_other_bytes_name_both_digests(self) -> None:
        project = Project()
        self.addCleanup(project.close)
        built = project.jar("0.1.0")
        staging = project.root / "staging/org/open-fitness-framework/off-checks-inspire-tn/0.1.0"
        staging.mkdir(parents=True)
        (staging / built.name).write_bytes(built.read_bytes())
        digest = quiet(release_tn.check_plugin_jar, project.root, "0.1.0", project.root / "staging")
        self.assertEqual(digest, hashlib.sha256(built.read_bytes()).hexdigest())

        (staging / built.name).write_bytes(built.read_bytes() + b"x")
        staged = hashlib.sha256(built.read_bytes() + b"x").hexdigest()
        with self.assertRaises(release_tn.Failure) as raised:
            release_tn.check_plugin_jar(project.root, "0.1.0", project.root / "staging")
        self.assertIn(digest, str(raised.exception))
        self.assertIn(staged, str(raised.exception))

    def test_a_missing_staged_jar_fails(self) -> None:
        project = Project()
        self.addCleanup(project.close)
        project.jar("0.1.0")
        (project.root / "staging").mkdir()
        with self.assertRaisesRegex(release_tn.Failure, "staged plug-in JAR"):
            release_tn.check_plugin_jar(project.root, "0.1.0", project.root / "staging")


class AssetsTest(unittest.TestCase):
    def make(self, project: Project) -> Path:
        project.jar("0.1.0")
        out = project.root / "out"
        env = {k: v for k, v in os.environ.items() if k != "RUNNER_TEMP"}
        with unittest.mock.patch.dict(os.environ, env, clear=True):
            quiet(release_tn.assets, project.root, "0.1.0", out)
        return out

    def test_writes_exactly_the_release_files(self) -> None:
        project = Project()
        self.addCleanup(project.close)
        out = self.make(project)
        self.assertEqual(
            sorted(p.name for p in out.iterdir()),
            sorted(
                NAMES
                + [
                    "off-checks-inspire-tn-0.1.0.jar",
                    "off-checks-inspire-tn-0.1.0-cyclonedx.json",
                    "off-checks-inspire-tn-artifacts-0.1.0.tar.gz",
                    "off-deploy-pack.json",
                ]
            ),
        )
        for name in NAMES:
            self.assertEqual((out / name).read_bytes(), definition(name[0]))

    def test_the_archive_is_the_artifact_directory_with_notice_and_license(self) -> None:
        project = Project()
        self.addCleanup(project.close)
        out = self.make(project)
        with tarfile.open(out / "off-checks-inspire-tn-artifacts-0.1.0.tar.gz") as tar:
            files = {m.name: tar.extractfile(m).read() for m in tar.getmembers() if m.isfile()}
            self.assertTrue(all(m.uid == 0 and m.mtime == 1796601600 for m in tar.getmembers()))
        top = "off-checks-inspire-tn-artifacts-0.1.0/"
        self.assertEqual(
            sorted(files),
            sorted(top + n for n in ["LICENSE", "NOTICE", "artifacts.json", "profiles/draft.json", "profiles/inspire-tn-road-routing-1.json", "s.zip"]),
        )
        self.assertEqual(files[top + "s.zip"], b"zip")
        self.assertEqual(files[top + "NOTICE"], NOTICE.encode())

    def test_the_pack_descriptor_names_the_release_files(self) -> None:
        project = Project()
        self.addCleanup(project.close)
        out = self.make(project)
        data = (out / "off-deploy-pack.json").read_bytes()
        self.assertTrue(data.endswith(b"}\n"))
        self.assertNotIn(b"\r", data)
        descriptor = json.loads(data)
        self.assertEqual(
            descriptor,
            {
                "formatVersion": 1,
                "name": "open-fitness-framework/off-checks-inspire-tn",
                "version": "0.1.0",
                "minimumOfeVersion": "0.2.0",
                "plugin": "off-checks-inspire-tn-0.1.0.jar",
                "artifacts": "off-checks-inspire-tn-artifacts-0.1.0.tar.gz",
                "definitions": sorted(NAMES),
                # draft.json is in artifacts/profiles/ too, but only listed profiles are published
                "profiles": ["off-checks-inspire-tn-artifacts-0.1.0/profiles/inspire-tn-road-routing-1.json"],
            },
        )
        for name in [descriptor["plugin"], descriptor["artifacts"], *descriptor["definitions"]]:
            self.assertTrue((out / name).is_file(), name)
        with tarfile.open(out / descriptor["artifacts"]) as tar:
            for name in descriptor["profiles"]:
                self.assertTrue(tar.getmember(name).isfile(), name)

    def test_a_listed_profile_must_be_a_profile(self) -> None:
        for content in [None, "{}", "[]", "no json"]:
            with self.subTest(content=content):
                project = Project()
                self.addCleanup(project.close)
                path = project.root / "artifacts/profiles/inspire-tn-road-routing-1.json"
                path.unlink() if content is None else path.write_text(content, encoding="utf-8")
                with self.assertRaisesRegex(release_tn.Failure, "inspire-tn-road-routing-1.json: the pack descriptor lists it"):
                    self.make(project)

    def test_the_repository_describes_its_own_pack(self) -> None:
        version = release_tn.pom_project_version((REPO / "pom.xml").read_text(encoding="utf-8")).split("-", 1)[0]
        descriptor = release_tn.pack_descriptor(REPO, version, NAMES)
        self.assertRegex(descriptor["minimumOfeVersion"], r"^\d+\.\d+\.\d+$")

    def test_the_archive_is_reproducible(self) -> None:
        project = Project()
        self.addCleanup(project.close)
        first = (self.make(project) / "off-checks-inspire-tn-artifacts-0.1.0.tar.gz").read_bytes()
        import shutil

        shutil.rmtree(project.root / "out")
        second = (self.make(project) / "off-checks-inspire-tn-artifacts-0.1.0.tar.gz").read_bytes()
        self.assertEqual(first, second)

    def test_a_jar_other_than_the_staged_one_fails(self) -> None:
        project = Project()
        self.addCleanup(project.close)
        project.jar("0.1.0")
        staging = project.root / "rt/staging/org/open-fitness-framework/off-checks-inspire-tn/0.1.0"
        staging.mkdir(parents=True)
        (staging / "off-checks-inspire-tn-0.1.0.jar").write_bytes(b"other")
        with unittest.mock.patch.dict(os.environ, {"RUNNER_TEMP": str(project.root / "rt")}):
            with self.assertRaisesRegex(release_tn.Failure, "differs from the JAR staged"):
                release_tn.assets(project.root, "0.1.0", project.root / "out")


RESULTS = {
    "run": {"size": "full"},
    "verdict": "passed",
    "variants": [
        {
            "variant": "valid",
            "assessment": {"checks": [{"title": "XML schema conformity", "durationSeconds": 95.4}]},
            "memory": {"figures": {"peakBytes": 1024 ** 3}},
            "liveHeap": {"peakBytes": 3 * 1024 ** 3 // 5, "budget": "within"},
            "runnerLayout": {"figures": {"checks": [{"title": "XML schema conformity", "durationSeconds": 130}], "memory": {"peakBytes": 3 * 1024 ** 3 // 2}}},
        },
        {
            "variant": "defects",
            "assessment": {"checks": [{"title": "XML schema conformity", "durationSeconds": 7}]},
            "memory": {"figures": {"peakBytes": 512 * 1024 ** 2}},
            "liveHeap": {"peakBytes": 9 * 1024 ** 3 // 10, "budget": "over budget"},
        },
    ],
}


class LiveHeapLabelsTest(unittest.TestCase):
    """PROJ-16 AC-9: the labels are the summary's, and a live heap not measured says so."""

    def test_labels_are_those_of_the_summary(self) -> None:
        report = (Path(__file__).resolve().parents[3] / "src/test/java/org/openfitnessframework/off/checks/inspire/tn/performance/Report.java").read_text(encoding="utf-8")
        self.assertIn(f'"{release_tn.LIVE_HEAP_LABEL}"', report)
        self.assertIn(f'"{release_tn.RUNNER_LIVE_HEAP}"', report)
        self.assertIn('"Container peak memory without page cache (includes the JVM\'s committed heap)"', report)

    def test_not_measured_and_missing(self) -> None:
        lines = release_tn.performance_lines(
            {"verdict": "passed", "variants": [{"variant": "valid", "liveHeap": {"peakBytes": -1, "budget": "not measured"}}, {"variant": "defects"}]},
            "u",
            "-",
        )
        self.assertIn("| Peak live heap (what the checks keep alive) | not measured | not measurable (fixed worker JVM) |", lines)
        self.assertIn("| Peak live heap (what the checks keep alive) | – | not measurable (fixed worker JVM) |", lines)


class NotesSectionTest(unittest.TestCase):
    def files(self, project: Project) -> Path:
        project.jar("0.1.0")
        out = project.root / "files"
        with unittest.mock.patch.dict(os.environ, {}, clear=True):
            quiet(release_tn.assets, project.root, "0.1.0", out)
        return out

    def test_lists_ofe_versions_definitions_artifacts_figures_and_terms(self) -> None:
        project = Project()
        self.addCleanup(project.close)
        files = self.files(project)
        section, unconfirmed = release_tn.notes_section(
            files, "0.1.0", CHANGELOG, NOTICE, RESULTS, "https://github.com/o/r/actions/runs/1", "-"
        )
        self.assertTrue(section.startswith(release_tn.SECTION_START))
        self.assertIn(release_tn.SECTION_END, section)
        self.assertIn("OFE 0.2.0, the first OFE release with the plug-in manifest; tested with OFE 0.2.0.", section)
        for name in NAMES:
            data = definition(name[0])
            self.assertIn(f"| `https://example.org/defs/{name[0]}/1.0` | 1.0 | `{hashlib.sha256(data).hexdigest()}` |", section)
        self.assertIn(f"| `https://example.org/artifacts/s/1` | `{'ab' * 32}` |", section)
        self.assertIn("| XML schema conformity | 1 min 35 s | 2 min 10 s |", section)
        # PROJ-16 AC-9: the in-process peak live heap next to the peak memory, with the summary's labels
        self.assertIn("| Peak live heap (what the checks keep alive) | 0.60 GiB ✅ within | not measurable (fixed worker JVM) |", section)
        self.assertIn(
            "| Container peak memory without page cache (includes the JVM's committed heap) | 1.00 GiB | 1.50 GiB |", section
        )
        self.assertIn("| Peak live heap (what the checks keep alive) | 0.90 GiB ⚠️ over budget | not measurable (fixed worker JVM) |", section)
        self.assertIn("| Container peak memory without page cache (includes the JVM's committed heap) | 0.50 GiB | – |", section)
        self.assertNotIn("| Peak memory |", section)
        self.assertIn("| XML schema conformity | 7 s | – |", section)
        self.assertIn("[Run and full summary](https://github.com/o/r/actions/runs/1)", section)
        self.assertEqual(unconfirmed, ["ISO 19139 schemas (gmd, gco) (NOTICE, group 3)", "INSPIRE registry codelists (NOTICE, group 5)"])
        self.assertIn("- The reuse terms of the ISO 19139 schemas (gmd, gco) (NOTICE, group 3) in the artifacts archive are still being clarified.", section)

    def test_without_a_performance_run_it_says_why(self) -> None:
        project = Project()
        self.addCleanup(project.close)
        section, _ = release_tn.notes_section(self.files(project), "0.1.0", CHANGELOG, "", None, "", "a pull request")
        self.assertIn("Not measured in this run: a pull request.", section)
        self.assertNotIn("Third-party terms", section)

    def test_a_rehearsal_uses_the_row_of_its_base_version(self) -> None:
        self.assertIn("tested with OFE 0.2.0", release_tn.supported_ofe(CHANGELOG, "0.1.0-rc.1"))
        with self.assertRaisesRegex(release_tn.Failure, "no row for 0.2.0"):
            release_tn.supported_ofe(CHANGELOG, "0.2.0")

    def test_the_minimum_ofe_is_the_bold_version_of_the_row(self) -> None:
        self.assertEqual(release_tn.minimum_ofe(CHANGELOG, "0.1.0-rc.1"), "0.2.0")
        for cell in ["0.2.0", "**0.2**", "**0.2.0-SNAPSHOT**", "at least **0.2.0**"]:
            with self.subTest(cell=cell), self.assertRaisesRegex(release_tn.Failure, "must start with a released version in bold"):
                release_tn.minimum_ofe(CHANGELOG.replace("**0.2.0**", cell), "0.1.0")

    def test_replacing_keeps_exactly_one_section(self) -> None:
        section = f"{release_tn.SECTION_START}\nnew\n{release_tn.SECTION_END}\n"
        old = f"{release_tn.SECTION_START}\nold\n{release_tn.SECTION_END}\n"
        body = "Component notes\n\n## Verify\n\n- x\n"
        once = release_tn.replace_section(body, section)
        self.assertEqual(once, body.rstrip() + "\n\n" + section)
        twice = release_tn.replace_section(body.rstrip() + "\n\n" + old, section)
        self.assertEqual(twice, once)
        self.assertEqual(release_tn.replace_section(once, section).count(release_tn.SECTION_START), 1)


class ReadmeNamesTest(unittest.TestCase):
    def test_names_with_the_version_placeholder(self) -> None:
        readme = "VERSION=1\noff-checks-inspire-tn-$VERSION.jar off-checks-inspire-tn-artifacts-${VERSION}.tar.gz SHA256SUMS"
        self.assertEqual(
            release_tn.readme_names(readme, "0.1.0"),
            ["SHA256SUMS", "off-checks-inspire-tn-0.1.0.jar", "off-checks-inspire-tn-artifacts-0.1.0.tar.gz"],
        )
        self.assertEqual(
            release_tn.check_readme(readme, ["off-checks-inspire-tn-0.1.0.jar", "SHA256SUMS"], "0.1.0"),
            ["README.md shows off-checks-inspire-tn-artifacts-0.1.0.tar.gz, which the release does not produce"],
        )

    def test_the_repository_readme_shows_the_release_files(self) -> None:
        readme = (REPO / "README.md").read_text(encoding="utf-8")
        shown = release_tn.readme_names(readme, "9.9.9")
        self.assertIn("off-checks-inspire-tn-9.9.9.jar", shown)
        self.assertIn("off-checks-inspire-tn-artifacts-9.9.9.tar.gz", shown)
        self.assertIn("SHA256SUMS", shown)


class PrepareTest(unittest.TestCase):
    """scripts/release/prepare with a stand-in for the component (RELEASE_COMPONENT_DIR)."""

    FAKE = """import sys, re, pathlib
args = sys.argv[1:]
root = pathlib.Path(args[args.index('--project') + 1])
version = args[args.index('prepare-version') + 1]
changelog = root / 'CHANGELOG.md'
text = changelog.read_text()
if '## [Unreleased]\\n\\n###' not in text:
    print('nothing to release', file=sys.stderr); sys.exit(1)
changelog.write_text(text.replace('## [Unreleased]', f'## [{version}] - 2026-12-10'))
pom = root / 'pom.xml'
pom.write_text(re.sub(r'<version>0.1.0-SNAPSHOT</version>', f'<version>{version}</version>', pom.read_text()))
"""

    def setUp(self) -> None:
        self.project = Project()
        self.addCleanup(self.project.close)
        root = self.project.root
        subprocess.run(["git", "init", "-q"], cwd=root, check=True)
        (root / "scripts/release").mkdir(parents=True)
        for name in ("prepare", "release_tn.py"):
            target = root / "scripts/release" / name
            target.write_bytes((SCRIPTS / name).read_bytes())
            target.chmod(0o755)
        component = root / "component/java-release"
        component.mkdir(parents=True)
        (component / "release.py").write_text(self.FAKE, encoding="utf-8")
        self.env = {**os.environ, "RELEASE_COMPONENT_DIR": str(root / "component")}

    def prepare(self, *args: str) -> subprocess.CompletedProcess:
        return subprocess.run(
            [str(self.project.root / "scripts/release/prepare"), *args],
            cwd=self.project.root,
            env=self.env,
            capture_output=True,
            text=True,
        )

    def test_sets_versions_and_records_every_definition(self) -> None:
        root = self.project.root
        done = self.prepare("0.1.0")
        self.assertEqual(done.returncode, 0, done.stderr)
        self.assertIn("<version>0.1.0</version>", (root / "pom.xml").read_text())
        self.assertIn("## [0.1.0] - 2026-12-10", (root / "CHANGELOG.md").read_text())
        readme = (root / "README.md").read_text()
        self.assertIn("\nVERSION=0.1.0\n", readme)
        self.assertIn("\n   VERSION=0.1.0\n", readme)
        record = json.loads((root / "src/build/released-definitions.json").read_text())
        self.assertEqual(len(record["definitions"]), 4)
        first = record["definitions"][0]
        self.assertEqual(first["id"], "https://example.org/defs/a/1.0")
        self.assertEqual(first["version"], "1.0")
        self.assertEqual(first["recordedBy"], "0.1.0")
        self.assertEqual(first["digest"], {"algorithm": "sha-256", "value": hashlib.sha256(definition("a")).hexdigest()})

    def test_a_later_preparation_adds_only_new_definitions(self) -> None:
        root = self.project.root
        self.assertEqual(self.prepare("0.1.0").returncode, 0)
        before = json.loads((root / "src/build/released-definitions.json").read_text())
        # a new definition version, and a changed one under a recorded version (AC-14 fails on that)
        (root / "src/main/resources/definitions/a-1.0.json").write_bytes(definition("a", extra="changed"))
        manifest_path = root / "src/main/resources/META-INF/ofe/plugin-manifest.json"
        data = json.loads(manifest_path.read_text())
        data["checks"][1]["definitions"][0]["path"] = "definitions/b-2.0.json"
        manifest_path.write_text(json.dumps(data))
        (root / "src/main/resources/definitions/b-2.0.json").write_bytes(definition("b", "2.0"))
        (root / "CHANGELOG.md").write_text((root / "CHANGELOG.md").read_text().replace("## [0.1.0]", "## [Unreleased]\n\n### Added\n- More.\n\n## [0.1.0]", 1))
        (root / "pom.xml").write_text((root / "pom.xml").read_text().replace("<version>0.1.0</version>", "<version>0.1.0-SNAPSHOT</version>", 1))
        done = self.prepare("0.1.1")
        self.assertEqual(done.returncode, 0, done.stderr)
        after = json.loads((root / "src/build/released-definitions.json").read_text())
        added = [d for d in after["definitions"] if d not in before["definitions"]]
        self.assertEqual([(d["id"], d["recordedBy"]) for d in added], [("https://example.org/defs/b/2.0", "0.1.1")])

    def test_fails_without_changes_for_a_wrong_version_or_nothing_to_release(self) -> None:
        root = self.project.root
        snapshot = {p: p.read_bytes() for p in root.rglob("*") if p.is_file() and ".git" not in p.parts}
        for args in (("0.1",), ("v0.1.0",), ("0.1.0-rc.1",)):
            done = self.prepare(*args)
            self.assertNotEqual(done.returncode, 0)
            self.assertIn("not a release version", done.stderr)
        (root / "CHANGELOG.md").write_text(CHANGELOG.replace("### Added\n- Something.\n", ""))
        snapshot[root / "CHANGELOG.md"] = (root / "CHANGELOG.md").read_bytes()
        done = self.prepare("0.1.0")
        self.assertNotEqual(done.returncode, 0)
        self.assertEqual({p: p.read_bytes() for p in root.rglob("*") if p.is_file() and ".git" not in p.parts}, snapshot)



if __name__ == "__main__":
    unittest.main()
