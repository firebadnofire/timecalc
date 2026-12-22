#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Publish the verified APK from this run and confirm anonymous downloads."""

import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import sys
import time
from tempfile import TemporaryDirectory
from urllib.error import HTTPError, URLError
from urllib.parse import quote, urlencode, urlsplit
from urllib.request import HTTPRedirectHandler, Request, build_opener, urlopen
from uuid import uuid4


class ReleaseError(Exception):
    pass


class NoApiRedirects(HTTPRedirectHandler):
    def redirect_request(self, request, fp, code, msg, headers, newurl):
        return None


def request(method, url, *, headers=None, data=None, missing_ok=False, destination=None):
    path = urlsplit(url).path
    error_prefix = f"{method} {path}"
    request_headers = {"User-Agent": "TimeCalc-Release/1.0"}
    request_headers.update(headers or {})
    if destination is not None:
        # Public download redirects may lead to object storage. Never attach API credentials.
        open_request = urlopen
    else:
        open_request = build_opener(NoApiRedirects()).open
    try:
        with open_request(Request(url, data=data, headers=request_headers, method=method), timeout=90) as response:
            if destination is not None:
                with destination.open("wb") as output:
                    shutil.copyfileobj(response, output)
                return None
            body = response.read()
            return json.loads(body) if body else None
    except HTTPError as error:
        if missing_ok and error.code == 404:
            return None
        raise ReleaseError(f"{error_prefix} returned HTTP {error.code}") from None
    except (URLError, OSError):
        raise ReleaseError(f"{error_prefix} could not complete") from None
    except ValueError:
        raise ReleaseError(f"{error_prefix} returned an invalid response") from None


class Repository:
    def __init__(self, api_url, name, token, github=False):
        if not re.fullmatch(r"[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+", name):
            raise ReleaseError("Expected an owner/repository pair")
        self.releases = f"{api_url.rstrip('/')}/repos/{name}/releases"
        self.commits = f"{api_url.rstrip('/')}/repos/{name}/commits"
        self.headers = {
            "Authorization": f"{'Bearer' if github else 'token'} {token}",
            "Accept": "application/vnd.github+json" if github else "application/json",
        }
        if github:
            self.headers["X-GitHub-Api-Version"] = "2022-11-28"
        self.github = github

    def api(self, method, url, *, payload=None, body=None, content_type=None, missing_ok=False):
        headers = self.headers.copy()
        if payload is not None:
            body = json.dumps(payload).encode()
            content_type = "application/json"
        if content_type:
            headers["Content-Type"] = content_type
        return request(method, url, headers=headers, data=body, missing_ok=missing_ok)

    def pages(self, url):
        for page in range(1, 1001):
            size = {"per_page" if self.github else "limit": 50}
            items = self.api("GET", f"{url}?{urlencode(dict(page=page, **size))}")
            if not items:
                return
            yield from items
        raise ReleaseError(f"Pagination limit exceeded for GET {urlsplit(url).path}")

    def find_release(self, tag):
        release = self.api("GET", f"{self.releases}/tags/{quote(tag, safe='')}", missing_ok=True)
        if release is not None:
            return release
        # Tag lookup can omit drafts. Authenticated listing also finds a draft after a failed run.
        return next((item for item in self.pages(self.releases) if item["tag_name"] == tag), None)

    def assets(self, url):
        return self.pages(url) if self.github else self.api("GET", url)

    def upload(self, release, apk):
        release_url = f"{self.releases}/{release['id']}"
        query = urlencode({"name": apk.name})
        data = apk.read_bytes()
        if self.github:
            url = release["upload_url"].split("{", 1)[0]
            if urlsplit(url).netloc != "uploads.github.com" or urlsplit(url).scheme != "https":
                raise ReleaseError("GitHub returned an unexpected upload host")
            return self.api("POST", f"{url}?{query}", body=data, content_type="application/vnd.android.package-archive")
        boundary = uuid4().hex
        content_type = f"multipart/form-data; boundary={boundary}"
        header = (
            f"--{boundary}\r\n"
            f'Content-Disposition: form-data; name="attachment"; filename="{apk.name}"\r\n'
            "Content-Type: application/vnd.android.package-archive\r\n\r\n"
        ).encode()
        body = header + data + f"\r\n--{boundary}--\r\n".encode()
        return self.api("POST", f"{release_url}/assets?{query}", body=body, content_type=content_type)

    def publish(self, tag, apk, download, verify):
        release = self.find_release(tag)
        prerelease = "-" in tag
        if release is None:
            release = self.api("POST", self.releases, payload={
                "tag_name": tag,
                "name": f"TimeCalc {tag}",
                "body": f"Signed TimeCalc Android APK for {tag}. The tag identifies the corresponding source.",
                "draft": True,
                "prerelease": prerelease,
            })
        release_url = f"{self.releases}/{release['id']}"
        assets_url = f"{release_url}/assets"
        matches = [asset for asset in self.assets(assets_url) if asset["name"] == apk.name]
        if release["draft"]:
            # Draft downloads can return 404 while authenticated. Replace the matching
            # APK using this run's verified file, preserving any unrelated attachments.
            for asset in matches:
                delete_url = f"{self.releases}/assets" if self.github else assets_url
                self.api("DELETE", f"{delete_url}/{asset['id']}")
            uploaded = self.upload(release, apk)
            if uploaded["name"] != apk.name or uploaded["size"] != apk.stat().st_size:
                raise ReleaseError("Draft attachment metadata did not match the staged APK")
            payload = {"draft": False, "prerelease": prerelease}
            if self.github and not prerelease:
                payload["make_latest"] = "true"
            self.api("PATCH", release_url, payload=payload)
            asset = uploaded
        elif matches:
            asset = matches[0]
            print(f"Reusing published {apk.name}")
        else:
            asset = self.upload(release, apk)

        # Refresh release metadata after publication before using the public download URL.
        asset_id = asset["id"]
        asset = next((item for item in self.assets(assets_url) if item["id"] == asset_id), None)
        if asset is None:
            raise ReleaseError(f"GET {urlsplit(assets_url).path} did not list uploaded attachment {asset_id}")
        request("GET", asset["browser_download_url"], destination=download)
        verify(download)
        if (release["draft"] or not matches) and digest(download) != digest(apk):
            raise ReleaseError(f"Public download differs from the verified APK: {apk.name}")
        print(f"Verified public download of {apk.name}")


def digest(file):
    return hashlib.sha256(file.read_bytes()).digest()


def apk_signers(apksigner, apk):
    process = subprocess.run(
        ["java", "-jar", str(apksigner), "verify", "--print-certs", str(apk)],
        capture_output=True, text=True, check=False,
    )
    fingerprints = re.findall(r"^Signer #\d+ certificate SHA-256 digest: (\w+)$", process.stdout, re.MULTILINE)
    if process.returncode or not fingerprints:
        raise ReleaseError(f"APK signature verification failed for {apk.name}")
    return sorted(fingerprints)


def required(primary, fallback=None):
    value = os.environ.get(primary) or (os.environ.get(fallback) if fallback else None)
    if not value:
        raise ReleaseError(f"Missing {primary}")
    return value


def main():
    tag = required("FORGEJO_REF_NAME", "GITHUB_REF_NAME")
    if not re.fullmatch(r"[vV][0-9]+\.[0-9]+\.[0-9]+(?:-[0-9A-Za-z]+(?:[.-][0-9A-Za-z]+)*)?", tag):
        raise ReleaseError("Invalid version tag")
    apk = Path("dist") / f"timecalc-{tag}.apk"
    if not apk.is_file():
        raise ReleaseError(f"Missing staged APK {apk}")
    sdk = Path(required("ANDROID_SDK_ROOT", "ANDROID_HOME"))
    apksigner = sdk / "build-tools" / "36.0.0" / "lib" / "apksigner.jar"
    signers = apk_signers(apksigner, apk)

    def verify(file):
        if apk_signers(apksigner, file) != signers:
            raise ReleaseError(f"The public APK for {tag} uses an unexpected signing certificate")

    forgejo = Repository(
        required("FORGEJO_API_URL", "GITHUB_API_URL"),
        required("FORGEJO_REPOSITORY", "GITHUB_REPOSITORY"),
        required("FORGEJO_TOKEN", "GITHUB_TOKEN"),
    )

    with TemporaryDirectory(prefix="timecalc-downloads-") as temp:
        published = Path(temp) / apk.name
        forgejo.publish(tag, apk, published, verify)
        mirror(published, Path(temp) / "mirror.apk", tag, verify)


def mirror(apk, download, tag, verify):
    owner = os.environ.get("GITHUB_RELEASE_OWNER")
    repo = os.environ.get("GITHUB_RELEASE_REPO")
    if not owner and not repo:
        return
    if not owner or not repo:
        raise ReleaseError("Set both GITHUB_RELEASE_OWNER and GITHUB_RELEASE_REPO")
    github = Repository("https://api.github.com", f"{owner}/{repo}", required("GH_KEY"), github=True)
    tag_url = f"{github.commits}/{quote('refs/tags/' + tag, safe='')}"
    local_commit = subprocess.check_output(["git", "rev-parse", "HEAD"], text=True).strip()
    for attempt in range(13):
        commit = github.api("GET", tag_url, missing_ok=True)
        if commit and commit["sha"] == local_commit:
            github.publish(tag, apk, download, verify)
            return
        if attempt < 12:
            print(f"Waiting for the mirrored GitHub tag {tag} (attempt {attempt + 1}/12)", flush=True)
            time.sleep(10)
    raise ReleaseError(f"GET {urlsplit(tag_url).path} did not resolve to the checked-out commit")


if __name__ == "__main__":
    try:
        main()
    except (ReleaseError, OSError, KeyError, subprocess.SubprocessError) as error:
        sys.exit(str(error))
