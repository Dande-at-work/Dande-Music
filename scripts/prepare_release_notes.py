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
    text = text.replace("Echo Adaptive Player", "Dande Adaptive Player")
    text = text.replace("https://echomusic.fun", f"https://github.com/{DANDE_REPO}/releases/latest")
    return text


_ALLOWED_TOP_SECTIONS = {
    "new features": "New Features",
    "features": "New Features",
    "bug fixes": "Bug Fixes",
    "bugfixes": "Bug Fixes",
    "fixes": "Bug Fixes",
}


def _strip_pr_and_author_refs(text: str) -> str:
    # Remove inline PR references like " (#1100)" or " (#1033, #1075, #1093)"
    text = re.sub(r"\s*\(#\d+(?:\s*,\s*#\d+)*\)", "", text)
    # Remove trailing "by @username" attributions
    text = re.sub(r"\s+by\s+@[\w-]+", "", text, flags=re.IGNORECASE)
    # Remove standalone "in <url>" PR links
    text = re.sub(r"\s+in\s+https://github\.com/\S+", "", text)
    return text.strip()


def filter_release_sections(body: str) -> list[tuple[str, list[tuple[str | None, list[str]]]]]:
    """Extract only New Features and Bug Fixes sections (with optional ### subheadings)."""
    sanitized = sanitize_branding(body or "").strip()
    ordered: dict[str, list[tuple[str | None, list[str]]]] = {}
    current_top: str | None = None
    current_sub: str | None = None
    current_items: list[str] = []

    def flush_sub() -> None:
        nonlocal current_items
        if current_top and current_items:
            ordered.setdefault(current_top, []).append((current_sub, current_items))
        current_items = []

    for raw_line in sanitized.splitlines():
        line = raw_line.strip()
        if not line:
            continue
        # Drop HTML tags (e.g., <img> banners) and markdown images
        if re.match(r"^<img\b", line, flags=re.IGNORECASE) or re.match(r"^!\[.*?\]\(.*?\)$", line):
            continue
        # Drop horizontal rules and footer lines
        if re.match(r"^---+$", line):
            flush_sub()
            current_top = None
            current_sub = None
            continue

        h2 = re.match(r"^#{1,2}\s+(.*)$", line)
        if h2:
            flush_sub()
            heading_key = h2.group(1).strip().strip("*").lower()
            current_top = _ALLOWED_TOP_SECTIONS.get(heading_key)
            current_sub = None
            continue

        h3 = re.match(r"^#{3,4}\s+(.*)$", line)
        if h3:
            if current_top:
                flush_sub()
                current_sub = h3.group(1).strip().strip("*")
            continue

        if not current_top:
            continue

        bullet = re.match(r"^[-*•]\s+(.*)$", line)
        item = _strip_pr_and_author_refs(bullet.group(1) if bullet else line)
        # Skip any stray contributor mention line
        if re.search(r"(^|[\s(])@[\w-]+", item):
            continue
        if item:
            current_items.append(item)

    flush_sub()
    return [(title, subs) for title, subs in ordered.items() if subs]


def build_clean_release_markdown(tag: str, body: str) -> str:
    sections = filter_release_sections(body)
    if not sections:
        return (
            f"## New Features\n\n"
            f"- Updated Dande Music to `{tag}`.\n"
        )

    parts: list[str] = []
    for top_title, subs in sections:
        parts.append(f"## {top_title}")
        for sub_title, items in subs:
            if sub_title:
                parts.append(f"\n### {sub_title}")
            for item in items:
                parts.append(f"- {item}")
        parts.append("")
    return "\n".join(parts).strip() + "\n"


def parse_markdown_to_changelog(version: str, body: str) -> dict:
    clean_version = version.lstrip("vVbB")
    sections_raw = filter_release_sections(body)
    sections: list[dict] = []

    for top_title, subs in sections_raw:
        flat_items: list[str] = []
        for sub_title, items in subs:
            if sub_title:
                for item in items:
                    flat_items.append(f"{sub_title}: {item}" if not item.startswith("**") else item)
            else:
                flat_items.extend(items)
        if flat_items:
            sections.append({"title": top_title, "items": flat_items})

    if not sections:
        sections.append(
            {
                "title": "New Features",
                "items": [f"Updated Dande Music to {version}."],
            }
        )

    return {
        "version": clean_version,
        "description": f"New features and bug fixes in Dande Music {version}.",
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
    clean_markdown = build_clean_release_markdown(tag, body)

    notes_out.parent.mkdir(parents=True, exist_ok=True)
    notes_out.write_text(clean_markdown, encoding="utf-8")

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
