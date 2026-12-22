#!/usr/bin/env python3
"""Safeguard Dande Music branding, applicationId, and repo URLs after an upstream sync."""

from pathlib import Path
import re

ROOT = Path(__file__).resolve().parent.parent


def replace_in_file(rel_path: str, replacements: list[tuple[str, str]]) -> bool:
    path = ROOT / rel_path
    if not path.exists():
        return False
    original = path.read_text(encoding="utf-8")
    updated = original
    for old, new in replacements:
        updated = updated.replace(old, new)
    if updated != original:
        path.write_text(updated, encoding="utf-8")
        print(f"[branding] Updated {rel_path}")
        return True
    return False


def main() -> None:
    changed = False

    # 1. Ensure applicationId stays com.music.dande
    gradle_path = ROOT / "app/build.gradle.kts"
    if gradle_path.exists():
        text = gradle_path.read_text(encoding="utf-8")
        new_text = re.sub(
            r'applicationId\s*=\s*(?:vivoIslandPackage\s*\?:\s*)?"echo\.music\.iad1tya"',
            lambda m: m.group(0).replace("echo.music.iad1tya", "com.music.dande"),
            text,
        )
        if new_text != text:
            gradle_path.write_text(new_text, encoding="utf-8")
            print("[branding] Restored applicationId = com.music.dande in app/build.gradle.kts")
            changed = True

    # 2. Ensure app_name.xml is Dande Music
    changed |= replace_in_file(
        "app/src/main/res/values/app_name.xml",
        [("<string name=\"app_name\">Echo Music</string>", "<string name=\"app_name\">Dande Music</string>")],
    )

    # 3. Ensure Fastlane title is Dande Music
    changed |= replace_in_file(
        "fastlane/metadata/android/en-US/title.txt",
        [("Echo Music", "Dande Music")],
    )

    # 4. Ensure Dande Music display strings across values XML files
    res_dir = ROOT / "app/src/main/res"
    if res_dir.exists():
        for xml in sorted(res_dir.glob("values*/**/*.xml")) + sorted(res_dir.glob("values*/*.xml")):
            try:
                text = xml.read_text(encoding="utf-8")
            except UnicodeDecodeError:
                continue
            updated = text.replace("Echo Music", "Dande Music")
            if updated != text:
                xml.write_text(updated, encoding="utf-8")
                print(f"[branding] Replaced 'Echo Music' -> 'Dande Music' in {xml.relative_to(ROOT)}")
                changed = True

    # 5. Ensure updater / commit / server URLs point to Dande-at-work/Dande-Music
    for rel in (
        "app/src/main/kotlin/com/music/echo/echomusic/updater/echomusicupdater.kt",
        "app/src/main/kotlin/com/music/echo/echomusic/commitscreen/commitscreen.kt",
        "app/src/main/kotlin/com/music/echo/echomusic/changelog/changelogscreen.kt",
        "app/src/main/kotlin/com/music/echo/listentogether/ListenTogetherServers.kt",
        "app/src/main/kotlin/com/music/echo/ui/screens/settings/UpdateSettings.kt",
    ):
        changed |= replace_in_file(
            rel,
            [("EchoMusicApp/Echo-Music", "Dande-at-work/Dande-Music")],
        )

    # 6. Ensure SearchableSettings uses Dande branding
    changed |= replace_in_file(
        "app/src/main/kotlin/com/music/echo/ui/screens/settings/SearchableSettings.kt",
        [("Echo Music", "Dande Music"), ("Echo Wrapped", "Dande Wrapped")],
    )

    # 7. Ensure deleted assets stay removed
    for deleted in ("assets/Echo-new.png",):
        p = ROOT / deleted
        if p.exists():
            p.unlink()
            print(f"[branding] Removed upstream asset {deleted}")
            changed = True

    if not changed:
        print("[branding] All Dande Music branding checks passed with no changes needed.")


if __name__ == "__main__":
    main()
