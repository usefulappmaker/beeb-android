# Beeb Preview development CI

[Beeb — Development CI](../.github/workflows/development-ci.yml) builds the debug application `org.beebplayer.android.debug`. It leaves the installed release package `org.beebplayer.android` alone. Unconfigured builds use a temporary debug identity. For in-place updates, use the same dedicated Preview certificate locally and in approved GitHub builds.

## Configure a fork or adopt upstream

1. Check who can push, manage Actions and change variables in **this repository**. Enable Actions if disabled. Allow the pinned checkout, setup-java, Gradle setup and artifact upload/download actions. Keep default workflow permissions read-only and disable workflow approval of PRs.
2. Look up each trusted human account. With an authenticated GitHub CLI, run `gh api user --jq '{login,id,type}'` for yourself or `gh api users/LOGIN --jq '{login,id,type}'` for someone else. Check the login and that the type is `User`. Use the numeric account ID, never the commit email or a guess based on a username.
3. In **Settings → Secrets and variables → Actions → Variables**, create the repository variable `BEEB_ALLOWED_ACTOR_IDS`. The value must be a JSON array of positive decimal strings. For example, `["12345"]` or `["12345","67890"]` with the example numbers replaced. Edit the whole array to add or remove people. Delete the variable or set `[]` to deny everyone. Cancel in-progress runs separately if revoking access.
4. Push the workflow and its helper together. Use a code or workflow change for the first run. Check **Actions → Beeb — Development CI**. Adoption on the default branch is a separate review decision.

Forks get the committed files. Repository variables, secrets and approvals stay with their owners. An upstream maintainer must choose their own accounts and policy. Check for inherited organisation variables of the same name. Do not grant an organisation-wide allowlist or secrets to untrusted repositories. The default ephemeral mode needs no secrets. Forks can opt in to persistent signing independently.

You can keep incoming PRs open to everyone. In [Actions settings](https://docs.github.com/en/repositories/managing-your-repositorys-settings-and-features/enabling-features-for-your-repository/managing-github-actions-settings-for-a-repository), require approval for **all external contributors**, even if they have contributed before. Review the proposed workflow itself before any approval. These are local choices for the receiving repository. They do not prevent a fork owner proposing changes upstream.

## What runs

| Event | Revision and work | Retention |
| --- | --- | --- |
| Branch push | Exact pushed SHA, unit tests, debug lint and debug APK. Skip deletions, tags and changes confined to Markdown or `docs/`. | 7 days |
| Internal PR opened, synchronized, reopened or ready for review | GitHub's proposed merge SHA, tests, lint and APK. Summary includes the PR head SHA and both branches. Check the PR's Checks tab. Resolve merge conflicts before expecting a merge run. | 3 days |
| Manual dispatch on a branch | Selected branch's event SHA and verification choice. Tag dispatches are rejected. | 7 days |

Choose **Actions → Beeb — Development CI → Run workflow**, then select any branch containing the workflow. [Manual dispatch](https://docs.github.com/en/actions/reference/workflows-and-actions/events-that-trigger-workflows#workflow_dispatch) first requires the workflow on the default branch. Until then use an authorised push. The only choices are `apk-only`, `with-tests` (APK and JVM tests) and `full` (both plus lint, the default). APK verification always runs.

The event actor's immutable ID must be allowed. For PRs the author must also be allowed, the source must be in this repository and each synchronization must come from an allowed sender. A different pusher is checked afresh. The event gate runs before runner allocation. A short job with no checkout and no token permissions validates the complete array and sender before allowing the build. Missing or empty configuration skips builds. Invalid JSON can fail the job condition, and wrong element types can fail validation. A skipped job is **not evidence that tests ran**.

[Re-runs inherit the original actor's privileges](https://docs.github.com/en/actions/how-tos/manage-workflow-runs/re-run-workflows-and-jobs). All jobs require the first attempt and matching actor and triggering actor. Even the original user must start a fresh event. This also blocks re-running just the failed build with an old authorisation result.

Push and manual builds supersede older builds for that exact branch. PRs supersede older builds for the same PR number. A push to an open PR can produce two builds because the branch tip and proposed merge answer different questions. PR metadata edits alone do not run the workflow. There is no emulator, device connection, publishing step or release task.

## Build and verify

The single `:app` module has debug and release variants and no flavours. The build uses Temurin 25, Java source/target 17, Gradle 9.1.0, AGP 9.0.1 with built-in Kotlin 2.2.10, SDK platform `android-37.0` and Build Tools 36.0.0. Minimum API is 26 and target API is 36. The existing Gradle configuration owns versionName and versionCode. AGP can warn about compile SDK 37 exceeding its tested range.

With the SDK and JDK configured, run the same full build locally.

```sh
./gradlew --no-daemon :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
```

The local APK is `app/build/outputs/apk/debug/app-debug.apk`. The workflow validates the wrapper JAR, uses the distribution checksum in the repository and caches Gradle state once via setup-gradle. PRs only read that cache. Treat executable Gradle inputs and caches as untrusted in any privileged process. On a public repository [standard hosted runners are free](https://docs.github.com/en/actions/concepts/billing-and-usage). Allow up to 3 minutes for authorisation, 30 for the build and 10 for optional signing, plus queue and approval time. Actual times depend on cache and SDK downloads. Monitor storage and retention, especially on private repositories where plan allowances and charges apply.

### Download and inspect

Sign in with read access, open a successful run and select the **Beeb-debug-…** artifact in its summary. Ignore the one-day `signing-input-…` transfer artifact. It holds only the disposable build output for the signer. The [download](https://docs.github.com/en/actions/how-tos/manage-workflow-runs/download-workflow-artifacts) is available independently of build permission until deleted or expired. Unzip it into an empty directory. Check `metadata.json` against the intended run, source SHA, PR merge SHA if applicable, and the certificate shown in the job summary. Use Android SDK Build Tools on your PATH.

```sh
shasum -a 256 -c ./*.apk.sha256   # or sha256sum -c ./*.apk.sha256
apksigner verify --print-certs ./*.apk
aapt2 dump badging ./*.apk
```

Verify the certificate SHA-256, package, debug flag and version before installing. The checksum covers the APK inside the archive. It detects file damage. An author who can change the workflow can change the APK and checksum together.

For a clean test device with ADB already authorised, select its serial explicitly.

```sh
adb devices
adb -s TEST_DEVICE_SERIAL install ./*.apk
```

For an existing Preview, compare the signer first. Use `adb -s TEST_DEVICE_SERIAL shell pm path org.beebplayer.android.debug`, then `adb -s TEST_DEVICE_SERIAL pull DEVICE_BASE_APK_PATH installed.apk` with the returned base path minus the `package:` prefix. Run `apksigner verify --print-certs installed.apk`. Use `adb -s TEST_DEVICE_SERIAL install -r DOWNLOADED_FILE.apk` only for matching certificates and a compatible versionCode. For `INSTALL_FAILED_UPDATE_INCOMPATIBLE`, preserve the existing installation and use a separate device or rebuild with its original key. Uninstalling removes local app data.

## Persistent Preview signing

### Local setup

Use a trusted checkout on macOS or Linux with Python 3.9+, Git and a JDK with `keytool`. Check the target of `git remote get-url --push origin`. For a differently named remote, append `--remote NAME` to either command below.

```sh
./scripts/setup-development-signing.sh
./build.sh :app:assembleDebug
```

The first command creates an owner-only PKCS12 key and random password under `~/.android/beeb/OWNER/REPOSITORY/` using lower-case names. It stores only the key identifier in ignored `local.properties`. Keep encrypted backups of **both** `beeb-development.p12` and `password`, and record the printed certificate fingerprint. Restore the pair in the same directory before setting up another machine. Running setup again reuses the identity. Never upload either file as an artifact or share it with another fork. GitHub cannot recover the private key for you.

Local debug builds in this checkout now use the dedicated key. Only build trusted code in an account that has access to it. Unconfigured checkouts retain Android's standard debug signing. Hosted Gradle builds ignore the local selection and use disposable keys. Neither setup nor the debug variant changes production signing. The first transition from a different certificate requires a fresh installation, with loss of Preview data if you uninstall. Subsequent builds with the same certificate and compatible versionCode support in-place updates.

### Enable signing for a repository

1. Configure `BEEB_ALLOWED_ACTOR_IDS` first. Use a GitHub plan supporting environment reviewers, an authenticated [GitHub CLI](https://cli.github.com/) with admin access and a reviewed, committed revision of this workflow and helper already pushed to the target repository. Check for conflicting organisation or repository secrets and variables. Reserve the `BEEB_DEBUG_*` and `BEEB_SIGNING_*` names for this environment.
2. Run `./scripts/setup-development-signing.sh --github`. Check the repository, reviewer, revision and certificate before typing the displayed repository name. This reuses or creates the local identity. Cancelling at the prompt keeps local setup and makes no remote changes.
3. The script creates the `development-signing` [environment](https://docs.github.com/en/actions/how-tos/deploy/configure-and-manage-deployments/manage-environments) and checks that the authenticated admin is the required reviewer. It allows self-review for a solo maintainer. It refuses a pre-existing environment with a different certificate or reviewer. For a team, arrange independent review and disable administrative bypass and self-approval where appropriate.
4. The environment pins `BEEB_DEBUG_CERT_SHA256` and `BEEB_SIGNING_REVISION`. The CLI encrypts `BEEB_DEBUG_KEYSTORE_BASE64`, `BEEB_DEBUG_KEYSTORE_PASSWORD`, `BEEB_DEBUG_KEY_ALIAS` and `BEEB_DEBUG_KEY_PASSWORD` as **environment secrets** from stdin. PKCS12 uses the same random password for both. Base64 is only an encoding. The repository switch `BEEB_PERSISTENT_DEBUG_SIGNING` is set to `true` last.
5. Trigger a fresh build. The switch accepts only `true`, `false` or unset. Unset or `false` produces an ephemeral APK. With `true`, missing credentials, an unexpected signer, mismatched workflow or a failed check stops signing. There is no automatic fallback or key regeneration.

### Approving a signing request

Every eligible branch, manual build and internal PR requires a separate **Review deployments** approval for persistent signing. The build can finish without access to the environment. Check the run, actor, source, exact tested commit and complete diff, including all workflows. For PRs review the proposed merge and the head revision. Reject unfamiliar jobs and never approve an altered signing job. A signed APK can replace an existing Preview and access its app data. The transfer expires after one day. Start a new build if it expires.

Only approve the **Sign Beeb Preview** job from the reviewed workflow. Compare the run's workflow with the pinned revision before approval, for example with `git diff TRUSTED_SHA TESTED_SHA -- .github/workflows/` after fetching both commits. To adopt a reviewed workflow update, re-run setup with `--github` from the new pushed revision. The signer's own comparison is a secondary check. A modified workflow could remove that check or request the same environment from another job. GitHub's required reviewer is the independent control. Limit repository write access and protect workflow changes.

The signing runner receives one file by artifact ID from the same run. It checks the workflow against the pinned revision, loads only the reviewed verifier from that revision, checks the input digest, debug package and signature, then uses SDK Build Tools to sign. Only the signing step receives credentials. It removes the temporary key on exit. No candidate checkout, Gradle task or restored cache runs there. The signer checks the pinned fingerprint and regenerates the checksum and metadata. The intermediate artifact is readable by repository readers and contains no key. The final APK is labelled `persistent` in the metadata and summary.

To disable signing, set the repository switch to `false` and cancel pending runs. Remove the environment secrets and any grants separately if revoking access. A different key cannot update previous installations. Never approve changes to a signing workflow simply because the triggering account was authorised.

A future rolling public download would need separate approval, reviewed source selection, isolated signing and a narrowly scoped publisher limited to the executing repository. This pipeline only uploads expiring Actions artifacts.

## Acceptance scenarios

These are policy expectations for the reviewed workflow. Verify hosted behaviour in the repository adopting it.

| # | Scenario | Expected result |
| --- | --- | --- |
| 1–4 | Allowed push to the CI branch, developer-tools, main or an arbitrary branch with this workflow | Full debug build for an eligible change on each branch. |
| 5 | Allowed manual branch run | Selected tasks once dispatch is registered on the default branch. |
| 6–8 | Internal feature-to-feature PR, PR to main, or PR update | Full merge validation when both accounts qualify. Supersede the prior run for that PR. |
| 9–11 | Unauthorised PR, new fork, or unlisted collaborator push | No build under this definition. Fork PRs are excluded even for allowed users. A new fork gets no account grants. |
| 12–13 | Re-run by another user or spoofed Git author | No re-run. Commit identity has no effect on the event actor check. |
| 14–15 | Changed workflow or Gradle code | Review workflow changes before allowing execution. Gradle code can run in eligible unprivileged builds. Treat output as untrusted. |
| 16–17 | Missing, empty or malformed allowlist | Skip or fail closed before checkout. |
| 18–19 | No persistent credentials or a version tag push | Ephemeral when unconfigured. Fail closed when enabled with missing credentials. No tag build. |
| 20 | Another signed-in reader | Can download the artifact while retained. |
| 21–22 | Upstream adoption or a new fork | Each repository configures its own IDs. Without them no builds run. |

For device acceptance, verify the downloaded files first. On a separate test device, check Preview starts, release data remains separate, and live and on-demand playback work. Repeat the physical remote, focus, captions, statistics, UHD and output checks in [VALIDATION.md](../VALIDATION.md) separately. Successful CI does not complete those checks.
