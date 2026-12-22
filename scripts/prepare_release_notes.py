#!/usr/bin/env python3
"""Check upstream Echo Music releases and prepare Dande-branded release notes & changelog.json."""

from __future__ import annotations

import argparse
import json
import os
import re
import sys
import urllib.error
import urllib.request
from pathlib import Path

UPSTREAM_REPO = "EchoMusicApp/Echo-Music"
DANDE_REPO = "Dande-at-work/Dande-Music"


def fetch_json(url: str, token: str | None = None) -> dict | list:
    headers = {
        "Accept": "application/vnd.github+json",
        "User-Agent": "Dande-Music-Auto-Release",
    }
    if token:
        headers["Authorization"] = f"Bearer {token}"
    req = urllib.request.Request(url, headers=headers)
    with urllib.request.urlopen(req, timeout=30) as resp:
        return json.loads(resp.read().decode("utf-8"))


def fetch_text(url: str, token: str | None = None) -> str:
    headers = {"User-Agent": "Dande-Music-Auto-Release"}
    if token:
        headers["Authorization"] = f"Bearer {token}"
    req = urllib.request.Request(url, headers=headers)
    with urllib.request.urlopen(req, timeout=30) as resp:
        return resp.read().decode("utf-8")


def parse_version(tag: str) -> tuple[int, ...]:
    clean = tag.strip().lstrip("vVbB")
    parts = []
    for part in clean.split("."):
        digits = "".join(ch for ch in part if ch.isdigit())
        if not digits:
            break
        parts.append(int(digits))
    return tuple(parts) if parts else (0,)


def is_newer(remote_tag: str, local_tag: str) -> bool:
    if not remote_tag:
        return False
    if not local_tag:
        return True
    r = parse_version(remote_tag)
    l = parse_version(local_tag)
    max_len = max(len(r), len(l))
    r_pad = r + (0,) * (max_len - len(r))
    l_pad = l + (0,) * (max_len - len(l))
    return r_pad > l_pad


def sanitize_branding(text: str) -> str:
    text = text.replace("EchoMusicApp/Echo-Music", DANDE_REPO)
    text = text.replace("Echo Music", "Dande Music")
    text = text.replace("echo music", "Dande Music")
    text = text.replace("https://echomusic.fun", f"https://github.com/{DANDE_REPO}/releases/latest")
    return text


def parse_markdown_to_changelog(version: str, body: str) -> dict:
    clean_version = version.lstrip("vVbB")
    sanitized = sanitize_branding(body or "").strip()

    description_lines: list[str] = []
    sections: list[dict] = []
    current_title: str | None = None
    current_items: list[str] = []

    for raw_line in sanitized.splitlines():
        line = raw_line.strip()
        if not line:
            continue
        # Drop image markdown lines from changelog items
        if re.match(r"^!\[.*?\]\(.*?\)$", line):
            continue
        heading = re.match(r"^#{1,4}\s+(.*)$", line)
        if heading:
            if current_title and current_items:
                sections.append({"title": current_title, "items": current_items})
            current_title = heading.group(1).strip().strip("*")
            current_items = []
            continue
        bullet = re.match(r"^[-*•]\s+(.*)$", line)
        if bullet:
            item = bullet.group(1).strip()
            if current_title is None:
                current_title = "What's New"
            current_items.append(item)
            continue
        if current_title is None:
            description_lines.append(line)
        else:
            current_items.append(line)

    if current_title and current_items:
        sections.append({"title": current_title, "items": current_items})

    if not sections:
        sections.append(
            {
                "title": "What's New",
                "items": [f"Synced with the latest Echo Music {version} update, keeping all Dande Music features and branding."],
            }
        )

    description = " ".join(description_lines).strip()
    if not description:
        description = f"Dande Music {version} — synced automatically with Echo Music {version}."

    return {
        "version": clean_version,
        "description": description,
        "changelog": sections,
    }


def write_github_output(values: dict[str, str]) -> None:
    out_path = os.environ.get("GITHUB_OUTPUT")
    if not out_path:
        for k, v in values.items():
            print(f"{k}={v}")
        return
    with open(out_path, "a", encoding="utf-8") as fh:
        for k, v in values.items():
            fh.write(f"{k}={v}\n")


def cmd_check(token: str | None) -> int:
    try:
        upstream = fetch_json(f"https://api.github.com/repos/{UPSTREAM_REPO}/releases/latest", token)
    except urllib.error.HTTPError as e:
        print(f"Failed to fetch upstream latest release: HTTP {e.code}", file=sys.stderr)
        write_github_output({"needs_release": "false", "release_tag": "", "version_name": ""})
        return 0

    if not isinstance(upstream, dict) or upstream.get("draft") or upstream.get("prerelease"):
        print("Latest upstream release is draft/prerelease or invalid; skipping auto-release.")
        write_github_output({"needs_release": "false", "release_tag": "", "version_name": ""})
        return 0

    upstream_tag = str(upstream.get("tag_name", "")).strip()
    version_name = upstream_tag.lstrip("vVbB")

    dande_latest = ""
    try:
        dande = fetch_json(f"https://api.github.com/repos/{DANDE_REPO}/releases/latest", token)
        if isinstance(dande, dict):
            dande_latest = str(dande.get("tag_name", "")).strip()
    except urllib.error.HTTPError as e:
        if e.code != 404:
            print(f"Warning: could not fetch Dande latest release: HTTP {e.code}", file=sys.stderr)

    # Also ensure this exact tag does not already exist on Dande Music
    tag_exists = False
    try:
        fetch_json(f"https://api.github.com/repos/{DANDE_REPO}/releases/tags/{upstream_tag}", token)
        tag_exists = True
    except urllib.error.HTTPError:
        tag_exists = False

    needs = (not tag_exists) and is_newer(upstream_tag, dande_latest)
    print(f"Upstream latest: {upstream_tag} | Dande latest: {dande_latest or 'none'} | tag_exists={tag_exists} | needs_release={needs}")
    write_github_output(
        {
            "needs_release": "true" if needs else "false",
            "release_tag": upstream_tag,
            "version_name": version_name,
        }
    )
    return 0


def cmd_prepare(tag: str, notes_out: Path, changelog_out: Path, token: str | None) -> int:
    try:
        release = fetch_json(f"https://api.github.com/repos/{UPSTREAM_REPO}/releases/tags/{tag}", token)
    except urllib.error.HTTPError:
        release = fetch_json(f"https://api.github.com/repos/{UPSTREAM_REPO}/releases/latest", token)

    if not isinstance(release, dict):
        raise RuntimeError("Invalid GitHub release payload")

    body = str(release.get("body") or "").strip()
    sanitized_body = sanitize_branding(body)

    if not sanitized_body:
        sanitized_body = (
            f"## Dande Music {tag}\n\n"
            f"- Synced automatically with upstream Echo Music `{tag}`.\n"
            "- Preserves all Dande Music logos, branding, and custom features.\n"
        )
    else:
        sanitized_body = (
            f"{sanitized_body}\n\n---\n"
            f"_Automatically synced and built for **Dande Music** from upstream release `{tag}`._\n"
        )

    notes_out.parent.mkdir(parents=True, exist_ok=True)
    notes_out.write_text(sanitized_body, encoding="utf-8")

    # Prefer upstream changelog.json if present and valid, else generate from markdown body
    changelog_data = None
    for asset in release.get("assets", []):
        if isinstance(asset, dict) and asset.get("name") == "changelog.json":
            url = asset.get("browser_download_url")
            if url:
                try:
                    raw = fetch_text(url, token)
                    parsed = json.loads(sanitize_branding(raw))
                    if isinstance(parsed, dict) and "changelog" in parsed:
                        parsed["version"] = tag.lstrip("vVbB")
                        changelog_data = parsed
                except Exception as exc:
                    print(f"Warning: could not reuse upstream changelog.json: {exc}", file=sys.stderr)
            break

    if changelog_data is None:
        changelog_data = parse_markdown_to_changelog(tag, body)

    changelog_out.parent.mkdir(parents=True, exist_ok=True)
    changelog_out.write_text(json.dumps(changelog_data, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")
    print(f"Prepared {notes_out} and {changelog_out} for {tag}")
    return 0


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    sub = parser.add_subparsers(dest="cmd", required=True)

    sub.add_parser("check", help="Check if upstream has a newer stable release tag.")

    prep = sub.add_parser("prepare", help="Generate release_notes.md and changelog.json for a tag.")
    prep.add_argument("--tag", required=True, help="Release tag, e.g. v1.4.13")
    prep.add_argument("--notes-out", default="build/release/release_notes.md")
    prep.add_argument("--changelog-out", default="build/release/changelog.json")

    args = parser.parse_args()
    token = os.environ.get("GH_TOKEN") or os.environ.get("GITHUB_TOKEN") or None

    if args.cmd == "check":
        return cmd_check(token)
    if args.cmd == "prepare":
        return cmd_prepare(args.tag, Path(args.notes_out), Path(args.changelog_out), token)
    return 1


if __name__ == "__main__":
    raise SystemExit(main())
