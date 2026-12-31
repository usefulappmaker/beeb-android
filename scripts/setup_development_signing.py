# SPDX-License-Identifier: GPL-3.0-or-later
"""Set up a dedicated Beeb Preview key locally and optionally on GitHub."""

import argparse
import base64
import hashlib
import json
import os
from pathlib import Path
import re
import secrets
import shutil
import subprocess
import sys
import tempfile

ALIAS = "beeb-development"
ENVIRONMENT = "development-signing"
FLAG = "BEEB_PERSISTENT_DEBUG_SIGNING"
CERT = "BEEB_DEBUG_CERT_SHA256"
REVISION = "BEEB_SIGNING_REVISION"
LOCAL = Path("local.properties")
WORKFLOW = ".github/workflows/development-ci.yml"
HELPER = "scripts/development-apk.py"


def require(condition, message):
    if not condition:
        raise SystemExit(message)


def command(*args, data=None):
    # Never pass passwords or secret contents on the command line.
    result = subprocess.run(args, input=data, capture_output=True)
    if result.returncode:
        raise SystemExit(f"{args[0]} {args[1]} failed (exit {result.returncode}). "
                         "Check permissions, authentication and key files.")
    return result.stdout


def git(*args):
    return command("git", *args).decode().strip()


def repository(remote):
    url = git("remote", "get-url", "--push", "--all", remote)
    match = re.fullmatch(r"(?:https://github\.com/|git@github\.com:|ssh://git@github\.com/)"
                         r"([\w-][\w.-]*/[\w-][\w.-]*?)(?:\.git)?", url, re.ASCII)
    require(match, "Expected exactly one GitHub.com push URL without embedded credentials.")
    return match[1].lower()


def private(path):
    require(not path.is_symlink() and path.stat().st_uid == os.getuid()
            and not path.stat().st_mode & 0o077, f"Expected a private, owner-only path: {path}")


def local_key(repo, configured):
    # Generate into a private directory and publish both files together.
    directory = Path.home() / ".android" / "beeb" / repo
    require(directory.resolve() == directory and not directory.is_relative_to(Path.cwd()),
            "Refusing a symlinked key directory or a key inside the repository.")
    directory.parent.mkdir(parents=True, exist_ok=True)
    java = Path(os.environ.get("JAVA_HOME", "/Applications/Android Studio.app/Contents/jbr/Contents/Home"))
    tool = java / "bin/keytool"
    if not tool.is_file():
        tool = "keytool"
    if not directory.exists():
        require(not configured, "Configured identity missing. Restore it from backup.")
        with tempfile.TemporaryDirectory(dir=directory.parent) as temporary:
            stage = Path(temporary) / "key"
            stage.mkdir()
            password = stage / "password"
            password.write_text(secrets.token_urlsafe(36))
            command(tool, "-genkeypair", "-alias", ALIAS, "-storetype", "PKCS12",
                    "-keystore", stage / "beeb-development.p12", "-storepass:file", password,
                    "-keypass:file", password, "-keyalg", "RSA", "-keysize", "3072",
                    "-validity", "10000", "-dname", "CN=Beeb Preview Development")
            stage.rename(directory)
    private(directory)
    store = directory / "beeb-development.p12"
    password = directory / "password"
    for path in (store, password):
        require(path.is_file(), "Incomplete identity. Restore both files from backup. No key was replaced.")
        private(path)
    der = command(tool, "-exportcert", "-keystore", store, "-storetype", "PKCS12",
                  "-alias", ALIAS, "-storepass:file", password)
    fingerprint = hashlib.sha256(der).hexdigest()
    print(f"Private key directory: {directory}\nCertificate SHA-256: {fingerprint}")
    print("Back up the keystore and password securely. Never commit either file.")
    return store, password, fingerprint


def check_checkout(repo):
    require(not LOCAL.is_symlink() and not git("ls-files", "local.properties")
            and git("check-ignore", "local.properties"), "local.properties must be private and ignored.")
    current = LOCAL.read_bytes() if LOCAL.exists() else b""
    existing = re.findall(rb"^\s*beeb\.debugKeyId\s*[:=\s]\s*(\S+)", current, re.M)
    require(not existing or existing == [repo.encode()], "This checkout already selects a different key.")
    return bool(existing)


def gh(*args, data=None):
    return command("gh", *args, data=data)


def api(endpoint, body=None):
    args = ["api", "--hostname", "github.com", endpoint]
    if body is None:
        return json.loads(gh(*args))
    return json.loads(gh(*args, "-X", "PUT", "--input", "-", data=json.dumps(body).encode()))


def remote_setup(repo, store, password, fingerprint):
    require(shutil.which("gh"), "Install GitHub CLI and authenticate with gh auth login.")
    user = api("user")
    root = "repos/" + repo
    info = api(root)
    require(user["type"] == "User" and info["full_name"].lower() == repo and info["permissions"]["admin"],
            "Expected an administrator of the selected GitHub repository.")
    revision = git("rev-parse", "HEAD")
    require(not git("status", "--porcelain", "--", WORKFLOW, HELPER), "Commit and review CI changes first.")
    for file in (WORKFLOW, HELPER):
        remote = api(f"{root}/contents/{file}?ref={revision}")
        require(remote["sha"] == git("rev-parse", f"HEAD:{file}"), "Review and push the signing revision first.")
    variables = {v["name"]: v["value"] for v in api(root + "/actions/variables?per_page=100")["variables"]}
    allowed = json.loads(variables.get("BEEB_ALLOWED_ACTOR_IDS", "[]"))
    require(isinstance(allowed, list) and str(user["id"]) in allowed
            and all(isinstance(i, str) and re.fullmatch("[1-9][0-9]*", i) for i in allowed),
            "Configure BEEB_ALLOWED_ACTOR_IDS with your numeric ID before enabling signing.")
    endpoint = root + "/environments/" + ENVIRONMENT
    names = [env["name"].lower() for env in api(root + "/environments?per_page=100")["environments"]]
    require(len(names) < 100, "Review environment settings manually before proceeding.")
    exists = ENVIRONMENT in names
    if exists:
        settings = api(endpoint + "/variables?per_page=100")["variables"]
        pinned = {item["name"]: item["value"] for item in settings}.get(CERT)
        require(pinned == fingerprint, "Existing environment has no matching certificate pin. Refusing to replace it.")
    else:
        require(variables.get(FLAG, "false") == "false", "Persistent signing enabled without its environment.")
    print(f"GitHub target: {info['full_name']} / {ENVIRONMENT}")
    print(f"Required reviewer: {user['login']} ({user['id']}). Self-approval allowed for solo maintainers.")
    print(f"Trusted signing helper and workflow revision: {revision}")
    print("This uploads the four development secrets, pins the certificate and revision, "
          "and enables persistent signing. Review every deployment before approval.")
    require(input(f"Type {repo} to confirm: ").strip() == repo, "Cancelled. Local key retained.")
    if not exists:
        api(endpoint, {"reviewers": [{"type": "User", "id": user["id"]}], "prevent_self_review": False})
    rules = api(endpoint)["protection_rules"]
    reviewers = [p["reviewer"]["id"] for rule in rules if rule["type"] == "required_reviewers"
                 for p in rule["reviewers"] if p["type"] == "User"]
    require(reviewers == [user["id"]] and sum(len(rule.get("reviewers", [])) for rule in rules) == 1,
            "Required reviewer protection could not be verified. No secrets uploaded.")
    target = ["--repo", "github.com/" + repo]
    protected = target + ["--env", ENVIRONMENT]
    gh("variable", "set", CERT, *protected, data=fingerprint.encode())
    gh("variable", "set", REVISION, *protected, data=revision.encode())
    for name, value in {
        "BEEB_DEBUG_KEYSTORE_BASE64": base64.b64encode(store.read_bytes()),
        "BEEB_DEBUG_KEYSTORE_PASSWORD": password.read_bytes(),
        "BEEB_DEBUG_KEY_ALIAS": ALIAS.encode(),
        "BEEB_DEBUG_KEY_PASSWORD": password.read_bytes(),
    }.items():
        gh("secret", "set", name, *protected, data=value)
    gh("variable", "set", FLAG, *target, data=b"true")
    print("Persistent signing enabled. Open or update an internal PR, or start a manual branch build.")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--remote", default="origin", help="Git remote for this fork (default: origin)")
    parser.add_argument("--github", action="store_true", help="also configure GitHub after confirmation")
    args = parser.parse_args()
    require(not os.environ.get("CI") and not os.environ.get("GITHUB_ACTIONS"), "Run setup locally.")
    os.umask(0o077)
    os.environ.pop("GH_DEBUG", None)
    os.environ["GH_HOST"] = "github.com"
    os.environ["GH_PROMPT_DISABLED"] = "1"
    repo = repository(args.remote)
    configured = check_checkout(repo)
    key = local_key(repo, configured)
    if not configured:
        with LOCAL.open("ab") as local:
            local.write(f"\nbeeb.debugKeyId={repo}\n".encode())
    print("Local Preview signing configured.")
    if args.github:
        remote_setup(repo, *key)


if __name__ == "__main__":
    try:
        main()
    except (OSError, EOFError, json.JSONDecodeError) as error:
        sys.exit(f"Setup failed: {error}")
