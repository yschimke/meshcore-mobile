#!/usr/bin/env python3
"""Stage exact CI dependencies, verified by SHA-256, from sources that hold up on shared runners."""

import hashlib
import json
import os
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
import time
import urllib.error
import urllib.request

# Maven Central and the GitHub API both rate-limit shared CI runners (HTTP 429)
# and occasionally return 5xx. Retry those, honouring Retry-After when sent.
RETRY_STATUSES = {429, 500, 502, 503, 504}
ATTEMPTS = 5
MAX_DELAY = 60


def urlopen(request_or_url):
    for attempt in range(1, ATTEMPTS + 1):
        try:
            return urllib.request.urlopen(request_or_url, timeout=60)
        except urllib.error.HTTPError as error:
            if error.code not in RETRY_STATUSES or attempt == ATTEMPTS:
                raise
            retry_after = error.headers.get("Retry-After", "")
            delay = int(retry_after) if retry_after.isdigit() else 2 ** attempt
            reason = f"HTTP {error.code}"
        except urllib.error.URLError as error:
            if attempt == ATTEMPTS:
                raise
            delay = 2 ** attempt
            reason = str(error.reason)
        delay = min(delay, MAX_DELAY)
        url = getattr(request_or_url, "full_url", request_or_url)
        print(f"{url}: {reason}; retrying in {delay}s ({attempt}/{ATTEMPTS})", file=sys.stderr)
        time.sleep(delay)


def request(url, accept="application/vnd.github+json"):
    headers = {"Accept": accept}
    token = os.environ.get("GH_TOKEN") or os.environ.get("GITHUB_TOKEN")
    if token:
        headers["Authorization"] = "Bearer " + token
    return urlopen(urllib.request.Request(url, headers=headers))


def download(repo, tag, filename, destination):
    with request(f"https://api.github.com/repos/{repo}/releases/tags/{tag}") as response:
        release = json.load(response)
    asset = next(asset for asset in release["assets"] if asset["name"] == filename)
    digest = asset.get("digest") or ""
    if not digest.startswith("sha256:") or len(digest) != 71:
        raise RuntimeError(f"No SHA-256 digest for {filename}")
    destination.parent.mkdir(parents=True, exist_ok=True)
    if os.environ.get("GH_TOKEN") or os.environ.get("GITHUB_TOKEN"):
        subprocess.run(["gh", "release", "download", tag, "--repo", "github.com/" + repo,
                        "--pattern", filename, "--dir", str(destination.parent), "--clobber"], check=True)
    else:
        with request(asset["url"], "application/octet-stream") as source, destination.open("wb") as target:
            shutil.copyfileobj(source, target)
    with destination.open("rb") as source:
        actual = hashlib.file_digest(source, "sha256").hexdigest()
    if actual != digest.removeprefix("sha256:"):
        destination.unlink()
        raise RuntimeError(f"Release digest mismatch for {filename}")


def fetch_first(urls, destination, sha256=None):
    """Save the first URL that answers, trying the next on any HTTP or connection error."""
    destination.parent.mkdir(parents=True, exist_ok=True)
    last_error = None
    for url in urls:
        try:
            with urlopen(url) as source, destination.open("wb") as target:
                shutil.copyfileobj(source, target)
            break
        except OSError as error:
            last_error = error
            print(f"{url}: {error}; trying next source", file=sys.stderr)
    else:
        destination.unlink(missing_ok=True)
        raise last_error
    if sha256:
        with destination.open("rb") as source:
            actual = hashlib.file_digest(source, "sha256").hexdigest()
        if actual != sha256:
            destination.unlink()
            raise RuntimeError(f"Digest mismatch for {url}: expected {sha256}, got {actual}")


def prepare_maven(temporary):
    # ktfmt 0.65's compiler dependency; retain its published POM and transitive dependencies.
    # The digest is pinned here, not read from the GitHub API: callers without a token share the
    # runner IP's 60 requests an hour and fail with "HTTP 403: rate limit exceeded". Update both.
    version = "2.4.10"
    jar_sha256 = "9309638a2ee03e6bde9ef4b7444055a94b84ab906563675d71ff9aecb64da913"
    name = f"kotlin-compiler-embeddable-{version}"
    repository = temporary / "ci-maven"
    directory = repository / f"org/jetbrains/kotlin/kotlin-compiler-embeddable/{version}"
    maven_path = f"org/jetbrains/kotlin/kotlin-compiler-embeddable/{version}/{name}"
    mirror = f"https://maven-central.storage-download.googleapis.com/maven2/{maven_path}"
    central = f"https://repo.maven.apache.org/maven2/{maven_path}"
    release = f"https://github.com/JetBrains/kotlin/releases/download/v{version}/{name}"
    fetch_first([mirror + ".jar", release + ".jar", central + ".jar"], directory / (name + ".jar"), jar_sha256)
    fetch_first([mirror + ".pom", central + ".pom"], directory / (name + ".pom"))
    init = Path(os.environ.get("GRADLE_USER_HOME", Path.home() / ".gradle")) / "init.d/meshcore-ci-artifacts.init.gradle"
    init.parent.mkdir(parents=True, exist_ok=True)
    init.write_text(f"""// CI-only verified mirror of one unavailable Maven artifact.
def addMirror = {{ repositories ->
    repositories.with {{
        exclusiveContent {{
            forRepository {{ maven {{ url = uri('{repository.resolve().as_uri()}') }} }}
            filter {{ includeVersion('org.jetbrains.kotlin', 'kotlin-compiler-embeddable', '{version}') }}
        }}
    }}
}}
settingsEvaluated {{ settings ->
    addMirror(settings.dependencyResolutionManagement.repositories)
    if (settings.dependencyResolutionManagement.repositoriesMode.get().toString() == 'PREFER_PROJECT') {{
        gradle.afterProject {{ project ->
            if (!project.repositories.empty) addMirror(project.repositories)
        }}
    }}
}}
""")


def prepare_binaryen(temporary):
    version = "133"
    base = temporary / "binaryen-release"
    filename = f"binaryen-version_{version}-x86_64-linux.tar.gz"
    download("WebAssembly/binaryen", f"version_{version}", filename,
             base / f"version_{version}" / filename)
    with open(os.environ["GITHUB_ENV"], "a") as output:
        output.write("BINARYEN_DOWNLOAD_BASE_URL=" + base.resolve().as_uri() + "\n")


if __name__ == "__main__":
    temporary = Path(os.environ.get("RUNNER_TEMP", tempfile.gettempdir()))
    {"maven": prepare_maven, "binaryen": prepare_binaryen}[sys.argv[1]](temporary)
