# SPDX-License-Identifier: GPL-3.0-or-later
"""Verify the single Beeb Preview APK and stage only its public download files."""

import hashlib
import html
import json
import os
import re
import shutil
import subprocess
import zipfile
from datetime import datetime, timezone
from pathlib import Path


def slug(value):
    safe = re.sub(r"[^A-Za-z0-9._-]+", "-", value)[:64].strip("._-")
    return safe or "ref"


def inspect_apk(apk, tools):
    with zipfile.ZipFile(apk) as archive:
        if archive.testzip() is not None:
            raise ValueError("Corrupt APK entry")

    def inspect(tool, *args):
        return subprocess.check_output([tools / tool, *args, apk], text=True)

    badging = inspect("aapt2", "dump", "badging")
    package = re.search(
        r"^package: name='org\.beebplayer\.android\.debug' versionCode='([0-9]+)' versionName='([^']+)'",
        badging, re.MULTILINE,
    )
    if not package or "application-debuggable" not in badging.splitlines():
        raise ValueError("Expected a debuggable Beeb Preview APK")
    certificates = inspect("apksigner", "verify", "--print-certs")
    fingerprints = re.findall(
        r"^Signer #\d+ certificate SHA-256 digest: ([0-9a-fA-F]{64})$", certificates, re.MULTILINE
    )
    if len(fingerprints) != 1:
        raise ValueError("Expected exactly one verified signing certificate")
    return {
        "applicationId": "org.beebplayer.android.debug",
        "variant": "debug",
        "versionName": package[2],
        "versionCode": int(package[1]),
        "certificateSha256": fingerprints[0].lower(),
    }


def main():
    env = os.environ
    apk = Path("app/build/outputs/apk/debug/app-debug.apk")
    tools = Path(env["ANDROID_HOME"]) / "build-tools" / env["BUILD_TOOLS"]
    metadata = inspect_apk(apk, tools)
    pr = env["GITHUB_EVENT_NAME"] == "pull_request"
    event = json.loads(Path(env["GITHUB_EVENT_PATH"]).read_text())
    sha = env["GITHUB_SHA"]
    run = int(env["GITHUB_RUN_NUMBER"])
    if pr:
        request = event["pull_request"]
        source = request["head"]["ref"]
        label = f'PR-{int(request["number"])}'
        metadata.update(
            pullRequest=request["number"],
            destinationBranch=request["base"]["ref"],
            headCommit=request["head"]["sha"],
            testedMergeCommit=sha,
        )
    else:
        source = env["GITHUB_REF_NAME"]
        label = slug(source)

    name = f'Beeb-debug-{label}-v{slug(metadata["versionName"])}-{sha[:12]}-run{run}'
    directory = Path(env["RUNNER_TEMP"]) / "beeb-download"
    directory.mkdir()
    download = directory / f"{name}.apk"
    shutil.copyfile(apk, download)
    checksum = hashlib.sha256(download.read_bytes()).hexdigest()
    download.with_suffix(".apk.sha256").write_text(f"{checksum}  {download.name}\n")
    metadata.update(
        sourceBranch=source,
        commit=sha,
        builtAtUtc=datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),
        runNumber=run,
        verification=env["VERIFICATION"],
        apk=download.name,
        sizeBytes=download.stat().st_size,
        apkSha256=checksum,
        signing="ephemeral",
        updateCompatibility=(
            "Requires the same signing certificate and no versionCode downgrade. "
            "Expect a fresh install on a separate test device or emulator."
        ),
    )
    report = json.dumps(metadata, indent=2)
    (directory / "metadata.json").write_text(report + "\n")
    with open(env["GITHUB_STEP_SUMMARY"], "a") as summary:
        print("## Beeb Preview · debug APK\n", file=summary)
        print(f"<pre>{html.escape(report, quote=False)}</pre>", file=summary)
    with open(env["GITHUB_OUTPUT"], "a") as output:
        print(f"name={name}", file=output)


if __name__ == "__main__":
    main()
