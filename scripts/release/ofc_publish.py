#!/usr/bin/env python3
"""Publishing a release's definitions to the OFF Catalogue (OFC) (PROJ-13).

  ofc_publish.py check-run --event E --ref-type T --ref-name N [--version X.Y.Z]
  ofc_publish.py publish --files DIR --version X.Y.Z [--summary FILE]

check-run is the first job of the workflow "Publish to the OFC": a manual run must be on a tag
vX.Y.Z with a GitHub Release (not a draft or pre-release) and with OFC_BASE_URL set; a release run
(workflow_call) without OFC_BASE_URL ends successfully with a notice. It writes version= and
configured= to GITHUB_OUTPUT.

DIR holds the files of the GitHub Release vX.Y.Z (at least its .json files and SHA256SUMS). The OFC's
base URL comes from OFC_BASE_URL (an https:// URL ending with /), the publisher token from
OFC_PUBLISHER_TOKEN. The token is sent only to OFC_BASE_URL, only with GET v1/publisher and the
uploads, and only when something is to publish.

  1. The set: every .json file of the release that is an AssertionDefinition, each checked against
     SHA256SUMS and its build provenance attestation (gh attestation verify). Anything wrong: nothing
     is sent.
  2. Look-up without the token (GET v1/artifacts?id=..., all pages): our digest held under the id is
     "held", whoever published it; an id without refs is to publish; an id with only other digests is
     a "collision". Any collision: nothing is sent.
  3. Token check (GET v1/publisher), then POST v1/definitions per missing definition, in id order.

Transient failures (no connection, a timeout, 429, 5xx) repeat steps 2 and 3 with growing waits,
honouring Retry-After, for 10 minutes; permanent ones (a redirect, 401, 403, 409, 422, another 4xx)
stop at once. The summary lists each definition with id, version, digest and outcome.

Python standard library only. Never logs the token or a document's content. Exit code 1 on failure,
with "::error::" in GitHub Actions.
"""

from __future__ import annotations

import argparse
import base64
import email.utils
import hashlib
import http.client
import json
import os
import re
import socket
import ssl
import subprocess
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
from dataclasses import dataclass, field
from pathlib import Path
from typing import Callable

REPO = "open-fitness-framework/off-checks-inspire-tn"
# The repository of the release component, whose publish stage attests every release file but SHA256SUMS
SIGNER_REPO = "thorsten-reitz/factory-pipelines"
RETRY_WINDOW = 600.0
WAITS = (5.0, 10.0, 20.0, 40.0, 60.0)
TIMEOUT = 30.0
MAX_PAGES = 1000
SUMS = "SHA256SUMS"

HELD = "held"
STORED = "stored"
COLLISION = "collision"
NOT_SENT = "not sent"
TO_PUBLISH = "to publish"


class Failure(Exception):
    """The run fails at once; the message says why (never the token or a document's content)."""


class Transient(Exception):
    """A failure worth retrying: no connection, a timeout, 429 or a 5xx."""

    def __init__(self, message: str, retry_after: float | None = None) -> None:
        super().__init__(message)
        self.retry_after = retry_after


class Collision(Failure):
    """At least one id holds other bytes in the OFC."""


def info(message: str) -> None:
    print(message, file=sys.stderr)


def error(message: str) -> None:
    prefix = "::error::" if os.environ.get("GITHUB_ACTIONS") == "true" else "error: "
    print(prefix + message, file=sys.stderr)


# --- The release files ------------------------------------------------------------------------------


@dataclass(frozen=True)
class Definition:
    file: str
    id: str
    version: str
    sha256: str
    data: bytes = field(repr=False)


def check_base_url(url: str | None) -> str:
    """OFC_BASE_URL must be an https:// URL with a host, ending with /, without query or credentials."""
    if not url:
        raise Failure("OFC_BASE_URL is not set")
    parts = urllib.parse.urlsplit(url)
    if parts.scheme != "https" or not parts.hostname:
        raise Failure("OFC_BASE_URL must be an https:// URL; nothing was sent")
    if not url.endswith("/") or parts.query or parts.fragment or "@" in parts.netloc:
        raise Failure("OFC_BASE_URL must end with / and have no query, fragment or credentials; nothing was sent")
    return url


def read_sums(files: Path) -> dict[str, str]:
    path = files / SUMS
    if not path.is_file():
        raise Failure(f"{SUMS}: missing from the release files; nothing was sent")
    sums: dict[str, str] = {}
    for line in path.read_text(encoding="utf-8").splitlines():
        if not line.strip():
            continue
        digest, _, name = line.partition(" ")
        name = name.lstrip(" ").lstrip("*")
        if len(digest) != 64 or not name:
            raise Failure(f"{SUMS}: a line is not '<sha256>  <file>'; nothing was sent")
        sums[name] = digest.lower()
    return sums


def gh_attestation(gh: str) -> Callable[[Path], bool]:
    """The attestation check of AC-2: built from this repository, signed by the release component.

    The component's publish stage, a reusable workflow of factory-pipelines, attests the definitions.
    With --repo alone, gh expects a workflow of this repository as the signer and refuses them.
    """

    def verify(path: Path) -> bool:
        result = subprocess.run(
            [gh, "attestation", "verify", str(path), "--repo", REPO, "--signer-repo", SIGNER_REPO],
            stdin=subprocess.DEVNULL,
            capture_output=True,
            text=True,
            check=False,
        )
        if result.returncode != 0:
            tail = (result.stderr or result.stdout).strip().splitlines()[-3:]
            info(f"{path.name}: gh attestation verify failed: " + " | ".join(tail))
        return result.returncode == 0

    return verify


def _assertion_definition(data: bytes) -> dict | None:
    try:
        document = json.loads(data)
    except ValueError:
        return None
    if isinstance(document, dict) and document.get("type") == "AssertionDefinition":
        return document
    return None


def release_definitions(files: Path, verify_attestation: Callable[[Path], bool]) -> list[Definition]:
    """The definition documents of the release, each checked against SHA256SUMS and its attestation."""
    sums = read_sums(files)
    for name in sorted(sums):
        if name.endswith(".json") and not (files / name).is_file():
            raise Failure(f"{name}: listed in {SUMS} but missing from the release files; nothing was sent")
    found: list[Definition] = []
    for path in sorted(p for p in files.iterdir() if p.is_file() and p.suffix == ".json"):
        data = path.read_bytes()
        document = _assertion_definition(data)
        if document is None:
            continue
        identifier, version = document.get("id"), document.get("version")
        if not isinstance(identifier, str) or not identifier or not isinstance(version, str) or not version:
            raise Failure(f"{path.name}: the definition has no id or version; nothing was sent")
        found.append(Definition(path.name, identifier, version, hashlib.sha256(data).hexdigest(), data))
    if not found:
        raise Failure("the release has no definition documents; nothing was sent")
    ids = [d.id for d in found]
    for identifier in sorted(set(ids)):
        if ids.count(identifier) > 1:
            raise Failure(f"two release files carry the id {identifier}; nothing was sent")
    for d in found:
        if d.file not in sums:
            raise Failure(f"{d.file}: not listed in {SUMS}; nothing was sent")
        if sums[d.file] != d.sha256:
            raise Failure(f"{d.file}: SHA-256 {d.sha256} does not match {SUMS} ({sums[d.file]}); nothing was sent")
    for d in found:
        if not verify_attestation(files / d.file):
            raise Failure(f"{d.file}: no valid build provenance attestation of {REPO}; nothing was sent")
    return sorted(found, key=lambda d: d.id.encode("utf-8"))


# --- HTTP -------------------------------------------------------------------------------------------


@dataclass(frozen=True)
class Response:
    status: int
    headers: dict[str, str]
    body: bytes

    def json(self) -> object:
        try:
            return json.loads(self.body)
        except ValueError:
            return None

    def problem(self) -> str:
        """The OFC's problem code, or '-' without one."""
        data = self.json()
        code = data.get("code") if isinstance(data, dict) else None
        return _safe(code) if isinstance(code, str) and code else "-"

    def violations(self) -> list[str]:
        data = self.json()
        items = data.get("violations") if isinstance(data, dict) else None
        found = []
        for item in items if isinstance(items, list) else []:
            if isinstance(item, dict):
                found.append(f"{_safe(item.get('code', '-'))} at '{_safe(item.get('pointer', ''))}'")
        return found


def _safe(value: object, limit: int = 200) -> str:
    """A value from the OFC's answer, fit for one log line: no control characters, bounded length."""
    text = "".join(c if c.isprintable() else "?" for c in str(value))
    return text if len(text) <= limit else text[:limit] + "…"


class _NoRedirect(urllib.request.HTTPRedirectHandler):
    """A redirect is answered as it is: the token must never follow it to another place."""

    def redirect_request(self, req, fp, code, msg, headers, newurl):  # noqa: ANN001, ANN201
        return None


def retry_after(value: str | None, now: Callable[[], float] = time.time) -> float | None:
    """Retry-After in seconds (delta-seconds or an HTTP date), or None."""
    if value is None:
        return None
    value = value.strip()
    if value.isdigit():
        return float(int(value))
    try:
        moment = email.utils.parsedate_to_datetime(value)
    except (TypeError, ValueError, IndexError):
        return None
    if moment is None:
        return None
    return max(0.0, moment.timestamp() - now())


class Client:
    """HTTPS requests without redirects; errors become Responses or Transient."""

    def __init__(self, timeout: float = TIMEOUT) -> None:
        self.timeout = timeout
        context = ssl.create_default_context()
        # Strict X.509 checks on every Python version (the default from Python 3.13 on)
        context.verify_flags |= ssl.VERIFY_X509_STRICT
        self.opener = urllib.request.build_opener(_NoRedirect(), urllib.request.HTTPSHandler(context=context))

    def send(self, method: str, url: str, headers: dict[str, str] | None = None, body: bytes | None = None) -> Response:
        request = urllib.request.Request(url, data=body, method=method, headers=headers or {})
        try:
            with self.opener.open(request, timeout=self.timeout) as answer:
                return Response(answer.status, {k.lower(): v for k, v in answer.headers.items()}, answer.read())
        except urllib.error.HTTPError as e:
            with e:
                body_bytes = e.read()
            return Response(e.code, {k.lower(): v for k, v in (e.headers or {}).items()}, body_bytes)
        except urllib.error.URLError as e:
            if isinstance(e.reason, ssl.SSLCertVerificationError):
                raise Failure(f"{method} {_path(url)}: the OFC's TLS certificate is not trusted") from None
            raise Transient(f"{method} {_path(url)}: no connection ({type(e.reason).__name__})") from None
        except (TimeoutError, socket.timeout):
            raise Transient(f"{method} {_path(url)}: timeout") from None
        except (ConnectionError, http.client.HTTPException, ssl.SSLError) as e:
            raise Transient(f"{method} {_path(url)}: no connection ({type(e).__name__})") from None


def _path(url: str) -> str:
    """The URL's path without the query, for messages."""
    return urllib.parse.urlsplit(url).path


def refuse(response: Response, what: str) -> Exception:
    """The exception for an unexpected answer: Transient for 429 and 5xx, Failure otherwise."""
    code = response.problem()
    message = f"{what}: {response.status} {code}"
    if response.status == 429 or response.status >= 500:
        return Transient(message, retry_after(response.headers.get("retry-after")))
    if 300 <= response.status < 400:
        return Failure(f"{what}: redirect {response.status} refused (the token never follows a redirect)")
    if response.status == 422:
        violations = response.violations()
        if violations:
            message += "; violations: " + "; ".join(violations)
    return Failure(message)


# --- The publication --------------------------------------------------------------------------------


class Publication:
    def __init__(
        self,
        base: str,
        definitions: list[Definition],
        token: str | None,
        client: Client,
        clock: Callable[[], float] = time.monotonic,
        sleep: Callable[[float], None] = time.sleep,
        window: float = RETRY_WINDOW,
    ) -> None:
        self.base = base
        self.definitions = definitions
        self.token = token
        self.client = client
        self.clock = clock
        self.sleep = sleep
        self.window = window
        self.outcome: dict[str, str] = {d.id: NOT_SENT for d in definitions}
        self.stored: set[str] = set()

    def run(self) -> None:
        """The whole publication with retries; raises Failure (or Collision) when it does not succeed."""
        start = self.clock()
        attempt = 0
        while True:
            try:
                self.once()
                return
            except Transient as t:
                wait = t.retry_after if t.retry_after is not None else WAITS[min(attempt, len(WAITS) - 1)]
                wait = max(wait, 1.0)
                attempt += 1
                elapsed = self.clock() - start
                if elapsed + wait >= self.window:
                    raise Failure(
                        f"gave up after {elapsed:.0f} s (retry window {self.window:.0f} s); last failure: {t}"
                    ) from None
                info(f"transient failure ({t}); the publication runs again in {wait:.0f} s")
                self.sleep(wait)

    def once(self) -> None:
        for d in self.definitions:
            if d.id not in self.stored:
                self.outcome[d.id] = NOT_SENT
        found = {d.id: self.look_up(d) for d in self.definitions}
        collisions = [i for i, state in found.items() if state == COLLISION]
        for identifier, state in found.items():
            if state == HELD and identifier not in self.stored:
                self.outcome[identifier] = HELD
            elif state == COLLISION:
                self.outcome[identifier] = COLLISION
        if collisions:
            raise Collision(
                "collision: "
                + ", ".join(collisions)
                + (" holds" if len(collisions) == 1 else " hold")
                + " other bytes in the OFC; nothing was sent. The OFC operator has to resolve it"
                " (ofc ownership reassign), or the definition needs a new version."
            )
        todo = [d for d in self.definitions if found[d.id] == TO_PUBLISH]
        if not todo:
            return
        token = (self.token or "").strip()
        if not token:
            raise Failure("OFC_PUBLISHER_TOKEN is not set; nothing was sent")
        self.check_token(token)
        for d in todo:
            self.upload(d, token)

    def look_up(self, d: Definition) -> str:
        digests: set[str] = set()
        cursor: str | None = None
        for _ in range(MAX_PAGES):
            query = {"id": d.id, "limit": "1000"}
            if cursor is not None:
                query["cursor"] = cursor
            url = self.base + "v1/artifacts?" + urllib.parse.urlencode(query, quote_via=urllib.parse.quote)
            response = self.client.send("GET", url, {"Accept": "application/json"})
            if response.status != 200:
                raise refuse(response, f"look-up of {d.id}")
            page = response.json()
            items = page.get("items") if isinstance(page, dict) else None
            if not isinstance(items, list):
                raise Failure(f"look-up of {d.id}: the answer is not a page of refs")
            for item in items:
                digest = item.get("digest") if isinstance(item, dict) else None
                value = digest.get("value") if isinstance(digest, dict) else None
                if isinstance(value, str):
                    digests.add(value.lower())
            following = page.get("next")
            if not following:
                break
            cursors = urllib.parse.parse_qs(urllib.parse.urlsplit(str(following)).query).get("cursor")
            if not cursors:
                raise Failure(f"look-up of {d.id}: the next page has no cursor")
            cursor = cursors[0]
        else:
            raise Failure(f"look-up of {d.id}: more than {MAX_PAGES} pages")
        if d.sha256 in digests:
            return HELD
        return COLLISION if digests else TO_PUBLISH

    def check_token(self, token: str) -> None:
        response = self.client.send(
            "GET", self.base + "v1/publisher", {"Accept": "application/json", "Authorization": "Bearer " + token}
        )
        if response.status != 200:
            raise refuse(response, "token check (GET v1/publisher)")
        data = response.json()
        if not isinstance(data, dict) or data.get("publisher") is not True:
            raise Failure("token check (GET v1/publisher): the token has no publisher role; nothing was sent")
        info("token check (GET v1/publisher): publisher role present")

    def upload(self, d: Definition, token: str) -> None:
        digest = base64.b64encode(bytes.fromhex(d.sha256)).decode("ascii")
        headers = {
            "Content-Type": "application/json",
            "Content-Digest": f"sha-256=:{digest}:",
            "Accept": "application/json",
            "Authorization": "Bearer " + token,
        }
        response = self.client.send("POST", self.base + "v1/definitions", headers, d.data)
        if response.status == 201:
            self.outcome[d.id] = STORED
            self.stored.add(d.id)
            info(f"{d.id}: stored")
        elif response.status == 200:
            self.outcome[d.id] = HELD
            info(f"{d.id}: held (the same bytes were already stored)")
        else:
            raise refuse(response, f"upload of {d.id}")


def summary(version: str, definitions: list[Definition], outcome: dict[str, str], result: str) -> str:
    lines = [
        f"### Publication to the OFC: v{version}",
        "",
        "| Definition | Version | SHA-256 | Outcome |",
        "|---|---|---|---|",
    ]
    for d in definitions:
        lines.append(f"| `{d.id}` | {d.version} | `{d.sha256}` | {outcome.get(d.id, NOT_SENT)} |")
    lines += ["", f"**Result:** {result}", ""]
    return "\n".join(lines)


def publish(
    files: Path,
    version: str,
    base_url: str | None,
    token: str | None,
    verify_attestation: Callable[[Path], bool],
    client: Client | None = None,
    window: float = RETRY_WINDOW,
    sleep: Callable[[float], None] = time.sleep,
) -> tuple[bool, str]:
    """The publication of AC-1 to AC-7; returns (success, summary)."""
    definitions: list[Definition] = []
    outcome: dict[str, str] = {}
    try:
        base = check_base_url(base_url)
        definitions = release_definitions(files, verify_attestation)
        info(f"release v{version}: {len(definitions)} definitions checked against {SUMS} and their attestations")
        publication = Publication(base, definitions, token, client or Client(), window=window, sleep=sleep)
        outcome = publication.outcome
        publication.run()
    except Failure as f:
        error(str(f))
        return False, summary(version, definitions, outcome, "failed: " + str(f))
    stored = sum(1 for v in outcome.values() if v == STORED)
    result = f"published: {stored} stored, {len(outcome) - stored} already held"
    if stored == 0:
        result += "; nothing was sent"
    return True, summary(version, definitions, outcome, result)


# --- The run (first job of the workflow) ----------------------------------------------------------

TAG = re.compile(r"v(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)")


def gh_release_state(gh: str) -> Callable[[str], tuple[bool, bool] | None]:
    """(draft, pre-release) of the GitHub Release of a tag, or None if the tag has none."""

    def state(tag: str) -> tuple[bool, bool] | None:
        repository = os.environ.get("GITHUB_REPOSITORY", REPO)
        result = subprocess.run(
            [gh, "release", "view", tag, "--repo", repository, "--json", "isDraft,isPrerelease"],
            stdin=subprocess.DEVNULL,
            capture_output=True,
            text=True,
            check=False,
        )
        if result.returncode != 0:
            return None
        data = json.loads(result.stdout)
        return bool(data.get("isDraft")), bool(data.get("isPrerelease"))

    return state


def check_run(
    event: str,
    ref_type: str,
    ref_name: str,
    version: str | None,
    base_url: str | None,
    release_state: Callable[[str], tuple[bool, bool] | None],
) -> tuple[str, bool]:
    """(version, OFC configured) of a run of "Publish to the OFC"; Failure says why it may not run."""
    manual = event == "workflow_dispatch"
    if manual:
        if ref_type != "tag":
            raise Failure(
                f"started on the branch {ref_name}: start \"Publish to the OFC\" on a release tag vX.Y.Z"
                " (Use workflow from → Tags); nothing was sent"
            )
        tag = ref_name
    else:
        tag = f"v{version}"
        if ref_type != "tag" or ref_name != tag:
            raise Failure(f"the run of {ref_name} may publish only its own tag, not {tag}; nothing was sent")
    if not TAG.fullmatch(tag):
        raise Failure(f"{tag} is not a release tag vX.Y.Z; rehearsals (vX.Y.Z-rc.N) are never published; nothing was sent")
    state = release_state(tag)
    if state is None:
        raise Failure(f"the tag {tag} has no GitHub Release; nothing was sent")
    if state != (False, False):
        raise Failure(f"the GitHub Release {tag} is a draft or a pre-release; nothing was sent")
    if not base_url:
        if manual:
            raise Failure("the repository variable OFC_BASE_URL is not set: no OFC is configured; nothing was sent")
        return tag[1:], False
    check_base_url(base_url)
    return tag[1:], True


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    sub = parser.add_subparsers(dest="command", required=True)
    p = sub.add_parser("publish", help="publish the definitions of a release's files")
    p.add_argument("--files", type=Path, required=True, help="the release files (at least *.json and SHA256SUMS)")
    p.add_argument("--version", required=True, help="the released version X.Y.Z, for the summary")
    p.add_argument("--summary", type=Path, help="append the summary (Markdown) to this file")
    p.add_argument("--gh", default="gh", help="the gh command for the attestation check")
    p.add_argument("--retry-window", type=float, default=RETRY_WINDOW, help=argparse.SUPPRESS)
    p = sub.add_parser("check-run", help="check a run of the workflow before the OFC is contacted")
    p.add_argument("--event", required=True)
    p.add_argument("--ref-type", required=True)
    p.add_argument("--ref-name", required=True)
    p.add_argument("--version", default="")
    p.add_argument("--gh", default="gh", help="the gh command for the release look-up")
    args = parser.parse_args(argv)
    if args.command == "check-run":
        return run_check(args)
    ok, text = publish(
        args.files,
        args.version,
        os.environ.get("OFC_BASE_URL"),
        os.environ.get("OFC_PUBLISHER_TOKEN"),
        gh_attestation(args.gh),
        window=args.retry_window,
    )
    print(text)
    if args.summary is not None:
        with open(args.summary, "a", encoding="utf-8") as out:
            out.write(text + "\n")
    return 0 if ok else 1


def run_check(args: argparse.Namespace) -> int:
    summary_file = os.environ.get("GITHUB_STEP_SUMMARY")
    try:
        version, configured = check_run(
            args.event, args.ref_type, args.ref_name, args.version or None,
            os.environ.get("OFC_BASE_URL"), gh_release_state(args.gh),
        )
    except Failure as f:
        error(str(f))
        text = f"### Publication to the OFC: not started\n\n{f}\n"
        code = 1
    else:
        outputs = os.environ.get("GITHUB_OUTPUT")
        if outputs:
            with open(outputs, "a", encoding="utf-8") as out:
                out.write(f"version={version}\nconfigured={'true' if configured else 'false'}\n")
        if configured:
            info(f"publishing the definitions of v{version} to the OFC")
            return 0
        message = (
            f"No OFC is configured (repository variable OFC_BASE_URL is not set): the definitions of v{version}"
            " were not published to the OFC. The release is complete; publish later by hand"
            " (docs/operations.md, section 10)."
        )
        print(("::notice::" if os.environ.get("GITHUB_ACTIONS") == "true" else "notice: ") + message, file=sys.stderr)
        text = f"### Publication to the OFC: v{version}\n\n{message}\n"
        code = 0
    if summary_file:
        with open(summary_file, "a", encoding="utf-8") as out:
            out.write(text)
    return code


if __name__ == "__main__":
    sys.exit(main())
