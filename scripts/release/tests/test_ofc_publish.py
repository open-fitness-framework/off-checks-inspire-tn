"""Tests of scripts/release/ofc_publish.py (PROJ-13).

Run: python3 -m unittest discover -s scripts/release/tests -t scripts/release/tests
Nothing here touches the network: the OFC is a scripted fake client. The stand-in OFC over HTTPS,
checked against the pinned openapi.yaml, is tested by OfcPublishTest in ./mvnw -B verify; the real
OFC by OfcPublishIT in the CI job with Docker.
"""

from __future__ import annotations

import base64
import hashlib
import io
import json
import sys
import tempfile
import unittest
import unittest.mock
import urllib.parse
from contextlib import redirect_stderr, redirect_stdout
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE.parent))

import ofc_publish  # noqa: E402
from ofc_publish import Failure, Publication, Response  # noqa: E402

BASE = "https://ofc.test.example/catalogue/"
TOKEN = "test-token-value"


def definition(identifier: str, version: str = "1.0", name: str = "x") -> bytes:
    return json.dumps(
        {"type": "AssertionDefinition", "id": identifier, "version": version, "name": name}, indent=2
    ).encode("utf-8")


def write_release(directory: Path, documents: dict[str, bytes], sums: dict[str, str] | None = None) -> None:
    lines = []
    for name, data in documents.items():
        (directory / name).write_bytes(data)
        lines.append(f"{hashlib.sha256(data).hexdigest()}  {name}")
    if sums is not None:
        lines = [f"{digest}  {name}" for name, digest in sums.items()]
    (directory / "SHA256SUMS").write_text("\n".join(lines) + "\n", encoding="utf-8")


def ok(_path: Path) -> bool:
    return True


def page(*digests: str, following: str | None = None) -> Response:
    items = [
        {
            "id": "x",
            "digest": {"algorithm": "sha-256", "value": d},
            "mediaType": "application/json",
            "size": 1,
            "artifactType": "definition",
            "storedAt": "2026-12-09T00:00:00Z",
            "href": "/artifacts/sha256/" + d,
        }
        for d in digests
    ]
    body: dict = {"items": items}
    if following:
        body["next"] = following
    return Response(200, {}, json.dumps(body).encode())


def problem(status: int, code: str, headers: dict[str, str] | None = None, **extra: object) -> Response:
    body = {"type": "about:blank", "title": code, "status": status, "code": code, **extra}
    return Response(status, headers or {}, json.dumps(body).encode())


class FakeClient:
    """Answers requests from a handler; records method, URL and headers."""

    def __init__(self, handler) -> None:  # noqa: ANN001
        self.handler = handler
        self.requests: list[tuple[str, str, dict[str, str], bytes | None]] = []

    def send(self, method, url, headers=None, body=None):  # noqa: ANN001, ANN201
        self.requests.append((method, url, dict(headers or {}), body))
        return self.handler(method, url, headers or {}, body)


def ids_of(url: str) -> str:
    return urllib.parse.parse_qs(urllib.parse.urlsplit(url).query)["id"][0]


class Ofc:
    """A small scripted OFC: what it holds per id, and optional answer overrides."""

    def __init__(self, held: dict[str, list[str]] | None = None, publisher: bool = True) -> None:
        self.held = held or {}
        self.publisher = publisher
        self.post_answers: list[Response] = []
        self.lookup_answers: list[Response] = []

    def __call__(self, method, url, headers, body):  # noqa: ANN001, ANN204
        path = urllib.parse.urlsplit(url).path
        if method == "GET" and path.endswith("/v1/artifacts"):
            if self.lookup_answers:
                return self.lookup_answers.pop(0)
            return page(*self.held.get(ids_of(url), []))
        if method == "GET" and path.endswith("/v1/publisher"):
            return Response(200, {}, json.dumps({"sub": "s", "publisher": self.publisher}).encode())
        if method == "POST" and path.endswith("/v1/definitions"):
            if self.post_answers:
                return self.post_answers.pop(0)
            document = json.loads(body)
            self.held.setdefault(document["id"], []).append(hashlib.sha256(body).hexdigest())
            return Response(201, {}, b"{}")
        raise AssertionError(f"unexpected request {method} {url}")


class ReleaseFiles(unittest.TestCase):
    def setUp(self) -> None:
        self.tmp = tempfile.TemporaryDirectory()
        self.dir = Path(self.tmp.name)

    def tearDown(self) -> None:
        self.tmp.cleanup()

    def test_only_definitions_sorted_by_id(self) -> None:
        write_release(
            self.dir,
            {
                "b.json": definition("https://d.example/b/1.0"),
                "a.json": definition("https://d.example/a/1.0"),
                "sbom-cyclonedx.json": b'{"bomFormat":"CycloneDX"}',
                "plugin.jar": b"PK",
            },
        )
        found = ofc_publish.release_definitions(self.dir, ok)
        self.assertEqual(["https://d.example/a/1.0", "https://d.example/b/1.0"], [d.id for d in found])
        self.assertEqual(["a.json", "b.json"], [d.file for d in found])

    def test_digest_mismatch_names_the_file(self) -> None:
        write_release(self.dir, {"a.json": definition("https://d.example/a/1.0")}, sums={"a.json": "0" * 64})
        with self.assertRaisesRegex(Failure, r"a\.json: SHA-256 .* does not match SHA256SUMS"):
            ofc_publish.release_definitions(self.dir, ok)

    def test_not_listed_in_sums(self) -> None:
        write_release(self.dir, {"a.json": definition("https://d.example/a/1.0")}, sums={})
        with self.assertRaisesRegex(Failure, r"a\.json: not listed in SHA256SUMS"):
            ofc_publish.release_definitions(self.dir, ok)

    def test_listed_file_missing(self) -> None:
        write_release(self.dir, {"a.json": definition("https://d.example/a/1.0")})
        with open(self.dir / "SHA256SUMS", "a", encoding="utf-8") as out:
            out.write("1" * 64 + "  gone.json\n")
        with self.assertRaisesRegex(Failure, r"gone\.json: listed in SHA256SUMS but missing"):
            ofc_publish.release_definitions(self.dir, ok)

    def test_missing_sums(self) -> None:
        (self.dir / "a.json").write_bytes(definition("https://d.example/a/1.0"))
        with self.assertRaisesRegex(Failure, "SHA256SUMS: missing"):
            ofc_publish.release_definitions(self.dir, ok)

    def test_missing_attestation_names_the_file(self) -> None:
        write_release(
            self.dir, {"a.json": definition("https://d.example/a/1.0"), "b.json": definition("https://d.example/b/1.0")}
        )
        with self.assertRaisesRegex(Failure, r"b\.json: no valid build provenance attestation"):
            ofc_publish.release_definitions(self.dir, lambda p: p.name != "b.json")

    def test_no_definitions(self) -> None:
        write_release(self.dir, {"sbom.json": b"{}"})
        with self.assertRaisesRegex(Failure, "no definition documents"):
            ofc_publish.release_definitions(self.dir, ok)

    def test_duplicate_id(self) -> None:
        write_release(
            self.dir,
            {"a.json": definition("https://d.example/a/1.0"), "b.json": definition("https://d.example/a/1.0", name="y")},
        )
        with self.assertRaisesRegex(Failure, "two release files carry the id"):
            ofc_publish.release_definitions(self.dir, ok)

    def test_gh_attestation_command(self) -> None:
        script = self.dir / "gh"
        log = self.dir / "args"
        script.write_text(f'#!/bin/sh\necho "$@" > "{log}"\n[ "$(basename "$3")" = "good.json" ]\n')
        script.chmod(0o755)
        verify = ofc_publish.gh_attestation(str(script))
        self.assertTrue(verify(self.dir / "good.json"))
        self.assertEqual(
            f"attestation verify {self.dir / 'good.json'} --repo open-fitness-framework/off-checks-inspire-tn"
            " --signer-repo thorsten-reitz/factory-pipelines",
            log.read_text().strip(),
        )
        with redirect_stderr(io.StringIO()):
            self.assertFalse(verify(self.dir / "bad.json"))


class BaseUrl(unittest.TestCase):
    def test_rules(self) -> None:
        self.assertEqual(BASE, ofc_publish.check_base_url(BASE))
        for bad in [None, "", "http://ofc.example/", "https://ofc.example", "https:///", "https://ofc.example/?a=b",
                    "https://u:p@ofc.example/", "ftp://ofc.example/"]:
            with self.subTest(bad=bad), self.assertRaises(Failure):
                ofc_publish.check_base_url(bad)


class RetryAfter(unittest.TestCase):
    def test_values(self) -> None:
        self.assertEqual(7.0, ofc_publish.retry_after("7"))
        self.assertIsNone(ofc_publish.retry_after(None))
        self.assertIsNone(ofc_publish.retry_after("soon"))
        moment = ofc_publish.retry_after("Wed, 09 Dec 2026 10:00:30 GMT", now=lambda: 1796810400.0)
        self.assertEqual(30.0, moment)


class Publishing(unittest.TestCase):
    def setUp(self) -> None:
        self.docs = [
            ofc_publish.Definition(f"{n}.json", f"https://d.example/{n}/1.0", "1.0", hashlib.sha256(data).hexdigest(), data)
            for n, data in ((n, definition(f"https://d.example/{n}/1.0")) for n in ("a", "b", "c"))
        ]
        self.slept: list[float] = []
        self.now = 0.0

    def publication(self, ofc: Ofc, token: str | None = TOKEN, window: float = 600.0) -> tuple[Publication, FakeClient]:
        client = FakeClient(ofc)

        def sleep(seconds: float) -> None:
            self.slept.append(seconds)
            self.now += seconds

        return Publication(BASE, self.docs, token, client, clock=lambda: self.now, sleep=sleep, window=window), client

    def run_quietly(self, publication: Publication) -> None:
        with redirect_stderr(io.StringIO()):
            publication.run()

    def test_empty_ofc_stores_all_in_id_order(self) -> None:
        ofc = Ofc()
        publication, client = self.publication(ofc)
        self.run_quietly(publication)
        self.assertEqual({d.id: "stored" for d in self.docs}, publication.outcome)
        posts = [r for r in client.requests if r[0] == "POST"]
        self.assertEqual([d.data for d in self.docs], [r[3] for r in posts])
        for (_, url, headers, body), d in zip(posts, self.docs):
            self.assertEqual(BASE + "v1/definitions", url)
            self.assertEqual("application/json", headers["Content-Type"])
            self.assertEqual(f"sha-256=:{base64.b64encode(hashlib.sha256(body).digest()).decode()}:", headers["Content-Digest"])
            self.assertEqual("Bearer " + TOKEN, headers["Authorization"])
        lookups = [r for r in client.requests if r[1].startswith(BASE + "v1/artifacts?")]
        self.assertTrue(lookups)
        self.assertTrue(all("Authorization" not in r[2] for r in lookups), "look-ups never carry the token")
        methods = [(r[0], urllib.parse.urlsplit(r[1]).path) for r in client.requests]
        self.assertEqual(("GET", "/catalogue/v1/publisher"), methods[3], "token check after the look-ups")

    def test_all_held_sends_nothing_and_never_uses_the_token(self) -> None:
        ofc = Ofc({d.id: [d.sha256] for d in self.docs})
        publication, client = self.publication(ofc, token=None)
        self.run_quietly(publication)
        self.assertEqual({d.id: "held" for d in self.docs}, publication.outcome)
        self.assertTrue(all(r[0] == "GET" and "/v1/artifacts?" in r[1] for r in client.requests))

    def test_partly_filled_only_missing_are_sent(self) -> None:
        a = self.docs[0]
        ofc = Ofc({a.id: ["f" * 64, a.sha256]})
        publication, client = self.publication(ofc)
        self.run_quietly(publication)
        self.assertEqual(["held", "stored", "stored"], [publication.outcome[d.id] for d in self.docs])
        self.assertEqual(2, sum(1 for r in client.requests if r[0] == "POST"))

    def test_collision_sends_nothing_and_names_the_ids(self) -> None:
        ofc = Ofc({self.docs[1].id: ["e" * 64]})
        publication, client = self.publication(ofc)
        with self.assertRaises(ofc_publish.Collision) as caught:
            self.run_quietly(publication)
        self.assertIn(self.docs[1].id, str(caught.exception))
        self.assertIn("OFC operator", str(caught.exception))
        self.assertIn("new version", str(caught.exception))
        self.assertEqual(["not sent", "collision", "not sent"], [publication.outcome[d.id] for d in self.docs])
        self.assertTrue(all(r[0] == "GET" and "Authorization" not in r[2] for r in client.requests))

    def test_lookup_follows_pages(self) -> None:
        a = self.docs[0]
        ofc = Ofc({d.id: [d.sha256] for d in self.docs[1:]})
        ofc.lookup_answers = [
            page("1" * 64, following="/v1/artifacts?id=x&cursor=abc%3D&limit=1000"),
            page(a.sha256),
        ]
        publication, client = self.publication(ofc)
        self.run_quietly(publication)
        self.assertEqual("held", publication.outcome[a.id])
        second = urllib.parse.parse_qs(urllib.parse.urlsplit(client.requests[1][1]).query)
        self.assertEqual(["abc="], second["cursor"])
        self.assertTrue(client.requests[1][1].startswith(BASE), "the next page is built on OFC_BASE_URL")

    def test_token_without_role_fails_before_sending(self) -> None:
        publication, client = self.publication(Ofc(publisher=False))
        with self.assertRaisesRegex(Failure, "no publisher role"):
            self.run_quietly(publication)
        self.assertFalse([r for r in client.requests if r[0] == "POST"])

    def test_token_refused(self) -> None:
        for status in (401, 403):
            ofc = Ofc()
            publication, client = self.publication(ofc)
            client.handler = lambda m, u, h, b, ofc=ofc, status=status: (
                problem(status, "AUTHENTICATION_FAILED") if u.endswith("v1/publisher") else ofc(m, u, h, b)
            )
            with self.subTest(status=status), self.assertRaisesRegex(Failure, f"GET v1/publisher\\): {status}"):
                self.run_quietly(publication)
            self.assertFalse([r for r in client.requests if r[0] == "POST"])

    def test_missing_token(self) -> None:
        publication, _ = self.publication(Ofc(), token="  ")
        with self.assertRaisesRegex(Failure, "OFC_PUBLISHER_TOKEN is not set"):
            self.run_quietly(publication)

    def test_503_with_retry_after_then_success(self) -> None:
        ofc = Ofc()
        ofc.post_answers = [problem(503, "GATEWAY_JWKS_UNAVAILABLE", {"retry-after": "3"})]
        publication, _ = self.publication(ofc)
        self.run_quietly(publication)
        self.assertEqual([3.0], self.slept)
        self.assertEqual({d.id: "stored" for d in self.docs}, publication.outcome)

    def test_stored_before_a_retry_stays_stored(self) -> None:
        ofc = Ofc()
        real = ofc.__call__
        calls = {"n": 0}

        def handler(m, u, h, b):  # noqa: ANN001, ANN202
            if m == "POST":
                calls["n"] += 1
                if calls["n"] == 2:
                    return problem(500, "INTERNAL_ERROR")
            return real(m, u, h, b)

        publication, client = self.publication(ofc)
        client.handler = handler
        self.run_quietly(publication)
        self.assertEqual({d.id: "stored" for d in self.docs}, publication.outcome)
        self.assertEqual([5.0], self.slept, "a growing wait without Retry-After starts at 5 s")

    def test_gives_up_after_the_window(self) -> None:
        publication, client = self.publication(Ofc(), window=20.0)
        client.handler = lambda m, u, h, b: problem(503, "GATEWAY_JWKS_UNAVAILABLE")
        with self.assertRaisesRegex(Failure, r"gave up after .*last failure: .*503 GATEWAY_JWKS_UNAVAILABLE"):
            self.run_quietly(publication)
        self.assertEqual([5.0, 10.0], self.slept)

    def test_transient_without_connection(self) -> None:
        publication, client = self.publication(Ofc(), window=4.0)

        def down(m, u, h, b):  # noqa: ANN001, ANN202
            raise ofc_publish.Transient("GET /v1/artifacts: no connection (ConnectionRefusedError)")

        client.handler = down
        with self.assertRaisesRegex(Failure, "no connection"):
            self.run_quietly(publication)

    def test_409_is_permanent(self) -> None:
        ofc = Ofc()
        ofc.post_answers = [Response(201, {}, b"{}"), problem(409, "VERSION_TAKEN")]
        publication, client = self.publication(ofc)
        with self.assertRaisesRegex(Failure, f"upload of {self.docs[1].id}: 409 VERSION_TAKEN"):
            self.run_quietly(publication)
        self.assertEqual([], self.slept)
        self.assertEqual(["stored", "not sent", "not sent"], [publication.outcome[d.id] for d in self.docs])

    def test_422_reports_violations(self) -> None:
        ofc = Ofc()
        ofc.post_answers = [
            problem(
                422,
                "INVALID_DEFINITION",
                violations=[
                    {"code": "SCHEMA_VIOLATION", "pointer": "/parameterSchema", "message": "m"},
                    {"code": "MISSING_MEMBER", "pointer": "/kind", "message": "m"},
                ],
            )
        ]
        publication, _ = self.publication(ofc)
        with self.assertRaisesRegex(
            Failure, "422 INVALID_DEFINITION; violations: SCHEMA_VIOLATION at '/parameterSchema'; MISSING_MEMBER at '/kind'"
        ):
            self.run_quietly(publication)

    def test_answer_values_are_one_line(self) -> None:
        ofc = Ofc()
        ofc.post_answers = [problem(422, "INVALID_DEFINITION\n::error::x", violations=[{"code": "A\rB", "pointer": "/p", "message": "m"}])]
        publication, _ = self.publication(ofc)
        with self.assertRaises(Failure) as caught:
            self.run_quietly(publication)
        self.assertNotIn("\n", str(caught.exception))
        self.assertNotIn("\r", str(caught.exception))

    def test_redirect_is_refused(self) -> None:
        publication, client = self.publication(Ofc())
        client.handler = lambda m, u, h, b: Response(302, {"location": "https://elsewhere.example/"}, b"")
        with self.assertRaisesRegex(Failure, "redirect 302 refused"):
            self.run_quietly(publication)
        self.assertEqual(1, len(client.requests))


class CheckRun(unittest.TestCase):
    released = staticmethod(lambda tag: (False, False))

    def test_release_run(self) -> None:
        self.assertEqual(("1.2.3", True), ofc_publish.check_run("push", "tag", "v1.2.3", "1.2.3", BASE, self.released))

    def test_release_run_without_ofc_is_a_notice(self) -> None:
        self.assertEqual(("1.2.3", False), ofc_publish.check_run("push", "tag", "v1.2.3", "1.2.3", None, self.released))

    def test_release_run_with_a_bad_url(self) -> None:
        with self.assertRaisesRegex(Failure, "https://"):
            ofc_publish.check_run("push", "tag", "v1.2.3", "1.2.3", "http://ofc.example/", self.released)

    def test_manual_run_on_a_release_tag(self) -> None:
        self.assertEqual(
            ("0.1.0", True), ofc_publish.check_run("workflow_dispatch", "tag", "v0.1.0", None, BASE, self.released)
        )

    def test_manual_run_refusals(self) -> None:
        cases = [
            (("workflow_dispatch", "branch", "main", None, BASE, self.released), "branch main"),
            (("workflow_dispatch", "tag", "v0.1.0-rc.1", None, BASE, self.released), "not a release tag"),
            (("workflow_dispatch", "tag", "x1", None, BASE, self.released), "not a release tag"),
            (("workflow_dispatch", "tag", "v0.1.0", None, BASE, lambda tag: None), "has no GitHub Release"),
            (("workflow_dispatch", "tag", "v0.1.0", None, BASE, lambda tag: (False, True)), "pre-release"),
            (("workflow_dispatch", "tag", "v0.1.0", None, None, self.released), "OFC_BASE_URL is not set"),
            (("push", "tag", "v0.1.0", "0.2.0", BASE, self.released), "only its own tag"),
        ]
        for args, message in cases:
            with self.subTest(args=args[:3]), self.assertRaisesRegex(Failure, message):
                ofc_publish.check_run(*args)

    def test_main_writes_outputs_and_notice(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            gh = Path(tmp) / "gh"
            gh.write_text('#!/bin/sh\necho \'{"isDraft":false,"isPrerelease":false}\'\n')
            gh.chmod(0o755)
            outputs, summary = Path(tmp) / "out", Path(tmp) / "summary"
            env = {"GITHUB_OUTPUT": str(outputs), "GITHUB_STEP_SUMMARY": str(summary), "OFC_BASE_URL": ""}
            with unittest.mock.patch.dict("os.environ", env), redirect_stderr(io.StringIO()) as err:
                code = ofc_publish.main(
                    ["check-run", "--event", "push", "--ref-type", "tag", "--ref-name", "v1.0.0", "--version", "1.0.0",
                     "--gh", str(gh)]
                )
            self.assertEqual(0, code)
            self.assertEqual("version=1.0.0\nconfigured=false\n", outputs.read_text())
            self.assertIn("No OFC is configured", summary.read_text())
            self.assertIn("No OFC is configured", err.getvalue())


class Workflows(unittest.TestCase):
    """AC-8 and AC-10 as far as the files show them; actionlint checks the rest."""

    def setUp(self) -> None:
        root = HERE.parents[2]
        self.publish = (root / ".github/workflows/ofc-publish.yml").read_text(encoding="utf-8")
        self.release = (root / ".github/workflows/release.yml").read_text(encoding="utf-8")
        self.others = {
            p.name: p.read_text(encoding="utf-8")
            for p in (root / ".github/workflows").glob("*.yml")
            if p.name != "ofc-publish.yml"
        }

    def test_token_only_in_the_publishing_job(self) -> None:
        for name, text in self.others.items():
            self.assertFalse("secrets.OFC_PUBLISHER_TOKEN" in text, f"{name} references the token")
        self.assertEqual(1, self.publish.count("secrets.OFC_PUBLISHER_TOKEN"))
        job = self.publish[self.publish.index("\n  publish:"):]
        self.assertIn("environment: ofc", job)
        self.assertIn("secrets.OFC_PUBLISHER_TOKEN", job)
        self.assertNotIn("secrets.", self.publish[: self.publish.index("\n  publish:")])

    def test_actions_pinned_to_a_sha(self) -> None:
        for line in self.publish.splitlines():
            if "uses:" in line:
                self.assertRegex(line, r"uses: [\w.-]+/[\w.-]+@[0-9a-f]{40} # v\d", line)

    def test_release_calls_it_after_notes_for_releases_only(self) -> None:
        job = self.release[self.release.index("\n  ofc:"):]
        self.assertIn("needs: [build, notes]", job)
        self.assertIn("needs.build.outputs.mode == 'release'", job)
        self.assertIn("uses: ./.github/workflows/ofc-publish.yml", job)
        self.assertNotIn("secrets", job)


class RealClient(unittest.TestCase):
    """The HTTP client itself, against a local server (plain HTTP: the client does not check the scheme)."""

    def test_redirect_is_not_followed_and_errors_are_answers(self) -> None:
        import http.server
        import threading

        seen: list[str] = []

        class Handler(http.server.BaseHTTPRequestHandler):
            def do_GET(self) -> None:  # noqa: N802
                seen.append(self.path)
                if self.path == "/redirect":
                    self.send_response(302)
                    self.send_header("Location", "/elsewhere")
                    self.end_headers()
                else:
                    body = b'{"code":"X"}'
                    self.send_response(503)
                    self.send_header("Retry-After", "2")
                    self.send_header("Content-Length", str(len(body)))
                    self.end_headers()
                    self.wfile.write(body)

            def log_message(self, *args) -> None:  # noqa: ANN002
                pass

        server = http.server.HTTPServer(("127.0.0.1", 0), Handler)
        thread = threading.Thread(target=server.serve_forever, daemon=True)
        thread.start()
        try:
            base = f"http://127.0.0.1:{server.server_address[1]}"
            client = ofc_publish.Client(timeout=5)
            answer = client.send("GET", base + "/redirect", {"Authorization": "Bearer " + TOKEN})
            self.assertEqual(302, answer.status)
            self.assertEqual(["/redirect"], seen, "the redirect is not followed")
            answer = client.send("GET", base + "/busy")
            self.assertEqual((503, "X", "2"), (answer.status, answer.problem(), answer.headers["retry-after"]))
        finally:
            server.shutdown()
            server.server_close()
        with self.assertRaises(ofc_publish.Transient):
            ofc_publish.Client(timeout=2).send("GET", base + "/gone")


class Cli(unittest.TestCase):
    def test_not_https_sends_nothing(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            out = io.StringIO()
            with redirect_stdout(out), redirect_stderr(io.StringIO()):
                ok_, text = ofc_publish.publish(Path(tmp), "0.1.0", "http://ofc.example/", TOKEN, ok)
            self.assertFalse(ok_)
            self.assertIn("https://", text)

    def test_summary_never_contains_token_or_content(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            directory = Path(tmp)
            data = definition("https://d.example/a/1.0", name="a-secret-looking-name")
            write_release(directory, {"a.json": data})
            ofc = Ofc()
            err = io.StringIO()
            with redirect_stderr(err):
                ok_, text = ofc_publish.publish(directory, "0.1.0", BASE, TOKEN, ok, client=FakeClient(ofc))
            self.assertTrue(ok_)
            self.assertIn("| `https://d.example/a/1.0` | 1.0 | `" + hashlib.sha256(data).hexdigest() + "` | stored |", text)
            self.assertIn("**Result:** published: 1 stored, 0 already held", text)
            for output in (text, err.getvalue()):
                self.assertNotIn(TOKEN, output)
                self.assertNotIn("a-secret-looking-name", output)

    def test_main_appends_summary(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            summary = Path(tmp) / "summary.md"
            env = {"OFC_BASE_URL": "http://ofc.example/"}
            with unittest.mock.patch.dict("os.environ", env), redirect_stdout(io.StringIO()), redirect_stderr(io.StringIO()):
                code = ofc_publish.main(["publish", "--files", tmp, "--version", "0.1.0", "--summary", str(summary)])
            self.assertEqual(1, code)
            self.assertIn("### Publication to the OFC: v0.1.0", summary.read_text())


if __name__ == "__main__":
    unittest.main()
