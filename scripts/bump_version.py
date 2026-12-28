#!/usr/bin/env python3
"""
Compute and apply the next semantic version and Android versionCode for OPACLY.

Reads `app/build.gradle.kts`, inspects commits since the latest `v*` Git tag
(using Conventional Commits), updates:
  - app/build.gradle.kts (versionCode, versionName)
  - fastlane/metadata/android/en-US/changelogs/<versionCode>.txt (<= 500 chars)
  - CHANGELOG.md (prepends new release section)

Writes `version_name`, `version_code`, `tag`, `bump`, and `notes_path` to
$GITHUB_OUTPUT when present.
"""

from __future__ import annotations

import datetime as dt
import os
import re
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
GRADLE_FILE = ROOT / "app" / "build.gradle.kts"
CHANGELOG_FILE = ROOT / "CHANGELOG.md"
FASTLANE_CHANGELOG_DIR = ROOT / "fastlane" / "metadata" / "android" / "en-US" / "changelogs"


def run_git(*args: str) -> str:
    result = subprocess.run(
        ["git", *args],
        cwd=ROOT,
        capture_output=True,
        text=True,
        check=False,
    )
    return result.stdout.strip()


def current_version(text: str) -> tuple[int, str]:
    code_match = re.search(r"versionCode\s*=\s*(\d+)", text)
    name_match = re.search(r'versionName\s*=\s*"(\d+)\.(\d+)\.(\d+)"', text)
    if not code_match or not name_match:
        raise SystemExit("Could not locate versionCode/versionName (X.Y.Z) in app/build.gradle.kts")
    version_name = f"{name_match.group(1)}.{name_match.group(2)}.{name_match.group(3)}"
    return int(code_match.group(1)), version_name


def existing_tags() -> set[str]:
    raw = run_git("tag", "-l", "v*")
    return {line.strip() for line in raw.splitlines() if line.strip()}


def latest_tag() -> str:
    return run_git("describe", "--tags", "--abbrev=0", "--match", "v*")


def commits_since(tag: str) -> list[str]:
    rng = f"{tag}..HEAD" if tag else "HEAD"
    raw = run_git("log", rng, "--no-merges", "--pretty=format:%s")
    lines = []
    for line in raw.splitlines():
        s = line.strip()
        if not s:
            continue
        if s.startswith("chore(release):") or "[skip ci]" in s or "[skip release]" in s:
            continue
        lines.append(s)
    return lines


def detect_bump(subjects: list[str]) -> str:
    if any("BREAKING CHANGE" in s or re.match(r"^[a-z]+(\([^)]+\))?!:", s) for s in subjects):
        return "major"
    if any(re.match(r"^feat(\([^)]+\))?:", s) for s in subjects):
        return "minor"
    return "patch"


def bump_semver(version: str, kind: str) -> str:
    major, minor, patch = (int(x) for x in version.split("."))
    if kind == "major":
        return f"{major + 1}.0.0"
    if kind == "minor":
        return f"{major}.{minor + 1}.0"
    return f"{major}.{minor}.{patch + 1}"


def build_fastlane_notes(subjects: list[str]) -> str:
    if not subjects:
        return "Maintenance updates and reliability improvements."
    lines = [f"- {s}" for s in subjects]
    out = []
    total = 0
    for line in lines:
        cost = len(line) + (1 if out else 0)
        if total + cost > 495:
            break
        out.append(line)
        total += cost
    if not out:
        return subjects[0][:495]
    return "\n".join(out)


def prepend_changelog(version: str, date_str: str, subjects: list[str]) -> None:
    if not CHANGELOG_FILE.exists():
        return
    text = CHANGELOG_FILE.read_text(encoding="utf-8")
    marker = f"## [{version}]"
    if marker in text:
        return
    bullets = "\n".join(f"- {s}" for s in (subjects or ["Automated release update."]))
    section = f"## [{version}] - {date_str}\n\n### Changes\n{bullets}\n\n---\n\n"
    first_release = re.search(r"(?m)^## \[", text)
    if first_release:
        idx = first_release.start()
        updated = text[:idx] + section + text[idx:]
    else:
        updated = text.rstrip() + "\n\n---\n\n" + section
    CHANGELOG_FILE.write_text(updated, encoding="utf-8")


def main() -> None:
    gradle_text = GRADLE_FILE.read_text(encoding="utf-8")
    code, name = current_version(gradle_text)
    tag = latest_tag()
    subjects = commits_since(tag)
    bump = detect_bump(subjects)

    next_code = code + 1
    next_name = bump_semver(name, bump)
    tags = existing_tags()
    while f"v{next_name}" in tags:
        next_name = bump_semver(next_name, "patch")
        next_code += 1

    updated_gradle = re.sub(r"versionCode\s*=\s*\d+", f"versionCode = {next_code}", gradle_text, count=1)
    updated_gradle = re.sub(r'versionName\s*=\s*"[^"]+"', f'versionName = "{next_name}"', updated_gradle, count=1)
    GRADLE_FILE.write_text(updated_gradle, encoding="utf-8")

    FASTLANE_CHANGELOG_DIR.mkdir(parents=True, exist_ok=True)
    fastlane_file = FASTLANE_CHANGELOG_DIR / f"{next_code}.txt"
    fastlane_notes = build_fastlane_notes(subjects)
    fastlane_file.write_text(fastlane_notes + "\n", encoding="utf-8")

    today = dt.datetime.now(dt.timezone.utc).strftime("%Y-%m-%d")
    prepend_changelog(next_name, today, subjects)

    notes_path = ROOT / "release_notes_auto.md"
    bullet_lines = "\n".join(f"- {s}" for s in (subjects or ["Automated release update."]))
    notes_path.write_text(bullet_lines + "\n", encoding="utf-8")

    next_tag = f"v{next_name}"
    print(f"Bumped {name} ({code}) -> {next_name} ({next_code}) [{bump}] -> {next_tag}")

    gh_output = os.getenv("GITHUB_OUTPUT")
    if gh_output:
        with open(gh_output, "a", encoding="utf-8") as out:
            out.write(f"version_name={next_name}\n")
            out.write(f"version_code={next_code}\n")
            out.write(f"tag={next_tag}\n")
            out.write(f"bump={bump}\n")
            out.write(f"notes_path={notes_path.name}\n")


if __name__ == "__main__":
    main()
