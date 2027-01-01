# SPDX-License-Identifier: GPL-3.0-or-later
"""Verify the single Beeb Preview APK and stage only its public download files."""

import argparse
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
    parser = argparse.ArgumentParser(description=__doc__)
    mode = parser.add_mutually_exclusive_group()
    mode.add_argument("--prepare", action="store_true")
    mode.add_argument("--verify-input", action="store_true")
    mode.add_argument("--persistent", action="store_true")
    args = parser.parse_args()
    env = os.environ
    temp = Path(env["RUNNER_TEMP"])
    apk = Path("app/build/outputs/apk/debug/app-debug.apk")
    tools = Path(env["ANDROID_HOME"]) / "build-tools" / env["BUILD_TOOLS"]
    if args.verify_input:
        apk = temp / "incoming/beeb-input.bin"
        if apk.is_symlink() or hashlib.sha256(apk.read_bytes()).hexdigest() != env["INPUT_SHA256"]:
            raise ValueError("Signing input digest mismatch")
        inspect_apk(apk, tools)
        return
    if args.persistent:
        apk = temp / "preview.apk"
    metadata = inspect_apk(apk, tools)
    if args.prepare:
        digest = hashlib.sha256(apk.read_bytes()).hexdigest()
        shutil.copyfile(apk, temp / "beeb-input.bin")
        with open(env["GITHUB_OUTPUT"], "a") as output:
            print(f"digest={digest}", file=output)
        with open(env["GITHUB_STEP_SUMMARY"], "a") as summary:
            print("### Preview awaiting signing approval", file=summary)
            print(f"\nCommit `{env['GITHUB_SHA']}`\n\nInput SHA-256 `{digest}`", file=summary)
        return
    if args.persistent and metadata["certificateSha256"] != env["EXPECTED_CERT"]:
        raise ValueError("Unexpected development signing certificate")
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
    directory = temp / "beeb-download"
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
        signing="persistent" if args.persistent else "ephemeral",
        updateCompatibility=(
            "Updates Preview with this signing certificate and no versionCode downgrade."
            if args.persistent else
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
