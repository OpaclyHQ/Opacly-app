# Releasing OPACLY on F-Droid

This guide explains what is already configured in this repository, what blocks official F-Droid acceptance today, and the exact steps for each distribution path.

## 1. What Is Already Configured (Ready Now)

- **Fastlane metadata** (`fastlane/metadata/android/en-US/`), automatically read by F-Droid, IzzyOnDroid, and Obtainium:
  - `title.txt` (`OPACLY`, <= 30 chars)
  - `short_description.txt` (<= 80 chars)
  - `full_description.txt` (<= 4000 chars)
  - `changelogs/9.txt`, `changelogs/10.txt` (<= 500 chars each)
  - `images/icon.png` (`512x512` PNG)
- **Dependency metadata block disabled** in `app/build.gradle.kts`:
  ```kotlin
  dependenciesInfo {
    includeInApk = false
    includeInBundle = false
  }
  ```
  This strips Google Play's proprietary signing dependency block that causes F-Droid/IzzyOnDroid scanners to reject APKs.
- **Recipe template** at `docs/fdroid/io.opacly.app.yml`.
- **Signed release pipeline** at `.github/workflows/android.yml` producing `app-release.apk` on every `v*` Git tag.

> **Important (Signing):** Configure `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, and `KEY_PASSWORD` in GitHub Repository Secrets so every release APK shares one permanent signing key. Debug-signed fallback APKs cannot be cleanly upgraded across builds if the ephemeral key changes.

---

## 2. Official F-Droid Readiness Status

Resolved in this repository:
- **License:** Switched [LICENSE.md](../LICENSE.md) to **`Apache-2.0`** (with explicit OPACLY trademark protection under Section 6).
- **100% FOSS product flavor (`foss`):**
  - Removed unused `firebase-bom`, `firebase-appcheck-recaptcha`, and `com.google.gms.google-services`.
  - Isolated `com.mappls.sdk:mappls-android-sdk`, `com.mappls.services.android`, `maven.mappls.com`, and `com.google.android.gms:play-services-location` strictly behind the `full` flavor (skipped completely when building `foss` or passing `-PfossOnly=true`).
  - Added pure-Android `LocationManager` (`src/foss/.../PlatformLocationSource.kt`) and unavailable map fallback (`src/foss/.../PlatformMapSurface.kt`) so the `foss` build retains live Photon geocoding search, facility listing, coordinate copy, and turn-by-turn directions.
- **ABI Splits:** Configured `armeabi-v7a`, `arm64-v8a`, `x86_64`, plus `universal` APKs in `app/build.gradle.kts`.
- **Category & Recipe:** Updated [docs/fdroid/io.opacly.app.yml](fdroid/io.opacly.app.yml) with `Categories: [Navigation]`, `License: Apache-2.0`, `gradle: [foss]`, `fossOnly=true`, and LF line endings.

Remaining items before opening the `fdroiddata` Merge Request:
1. Add 2–4 real phone screenshots under `fastlane/metadata/android/en-US/images/phoneScreenshots/`.
2. Configure permanent APK signing secrets (`KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`) if enabling Reproducible Builds.
3. Wait until the repo reaches 6 months public history (first commit `2026-07-03`), or declare an exception in the MR description.
4. Update `commit:` in `docs/fdroid/io.opacly.app.yml` to the latest full 40-char tag SHA.

---

## 3. Path A: Official F-Droid (`f-droid/fdroiddata`)

1. Choose an OSI-approved license for the Android client and update `LICENSE.md`.
2. Create a `foss` product flavor removing Mappls, Firebase/reCAPTCHA, and Play Services Location.
3. Add phone screenshots under `fastlane/metadata/android/en-US/images/phoneScreenshots/` (`1.png`, `2.png`, `3.png`, 1080x2400 or similar).
4. Push a clean tagged release (e.g. `v1.5.2`) containing `fastlane/metadata/`.
5. Fork `https://gitlab.com/fdroid/fdroiddata`.
6. Copy `docs/fdroid/io.opacly.app.yml` to `metadata/io.opacly.app.yml` inside your fork, update `License:` to your SPDX ID, set `gradle: [foss]`, and remove the placeholder comments.
7. Run locally with `fdroidserver`:
   ```bash
   fdroid readmeta
   fdroid lint io.opacly.app
   fdroid build -v -l io.opacly.app
   ```
8. Open a Merge Request to `fdroid/fdroiddata`.

---

## 4. Path B: Self-Hosted F-Droid Repository (Automated via GitHub Actions)

A complete automated workflow is ready at **[.github/workflows/fdroid-repo.yml](../.github/workflows/fdroid-repo.yml)**. It downloads the latest `app-release.apk` from GitHub Releases, pulls `fastlane/metadata/android/en-US/`, builds the signed F-Droid index (`index-v2.json` + landing page), and deploys it to **GitHub Pages** (`https://opaclyhq.github.io/Opacly-app/fdroid/repo`).

### One-Time Activation Steps (takes ~2 minutes)

1. **Make the repository public** (required for free GitHub Pages):
   - **GitHub -> Settings -> General -> Danger Zone -> Change repository visibility -> Public**
2. **Enable GitHub Pages:**
   - **GitHub -> Settings -> Pages -> Source -> GitHub Actions**
3. **Generate one permanent F-Droid repository signing key** (separate from your APK upload key; store a backup safely, never commit it):
   ```bash
   keytool -genkeypair -storetype PKCS12 -keystore fdroid-repo.p12 \
     -alias opacly-fdroid -keyalg RSA -keysize 4096 -validity 10000 \
     -dname "CN=OPACLY F-Droid Repo,O=OPACLY,C=IN"
   ```
4. **Upload the 4 secrets to GitHub Actions** (using `gh` CLI or **Settings -> Secrets and variables -> Actions**):
   - PowerShell (Windows):
     ```powershell
     $b64 = [Convert]::ToBase64String([IO.File]::ReadAllBytes("fdroid-repo.p12"))
     $b64 | gh secret set FDROID_KEYSTORE_BASE64
     gh secret set FDROID_KEY_ALIAS --body "opacly-fdroid"
     gh secret set FDROID_KEYSTORE_PASSWORD
     gh secret set FDROID_KEY_PASSWORD
     ```
   - *(Delete `fdroid-repo.p12` from your working folder afterwards and keep an offline backup.)*
5. **Run the workflow:**
   - Run **Actions -> Publish Self-Hosted F-Droid Repository -> Run workflow** (or publish any new `v*` release).
   - Open `https://opaclyhq.github.io/Opacly-app/` to copy your permanent `repo?fingerprint=<SHA256>` URL for F-Droid (**Settings -> Repositories -> Add**).

*(If you ever prefer running `fdroidserver` locally instead of GitHub Actions, see the template at [docs/fdroid/config.yml.example](fdroid/config.yml.example).)*

---

## 5. Path C: Obtainium (Zero Repo Setup)

Users can also install and auto-update directly from GitHub Releases today:
- Open **Obtainium** -> **Add App** -> paste `https://github.com/OpaclyHQ/Opacly-app`
- Obtainium automatically detects `app-release.apk` from each new `v*` GitHub Release.
