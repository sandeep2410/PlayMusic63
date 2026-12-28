#!/usr/bin/env python3
"""
Automatically updates README.md with the latest GitHub Release download box
and the complete Versions & APK Downloads table using the GitHub API.
"""
import json
import os
import re
import subprocess
import sys

REPO = os.environ.get("GITHUB_REPOSITORY", "sandeep2410/PlayMusic63")
README_PATH = os.environ.get("README_PATH", "README.md")


def fetch_releases():
    out = subprocess.check_output(
        ["gh", "api", f"repos/{REPO}/releases?per_page=50"],
        text=True,
    )
    return json.loads(out)


def fmt_size(num_bytes):
    if not num_bytes:
        return "—"
    return f"{num_bytes / (1024 * 1024):.2f} MB"


def build_sections(releases):
    published = [r for r in releases if not r.get("draft")]
    if not published:
        print("No published releases found.")
        return None, None

    latest_block = None
    rows = [
        "| Version | Date | APK File | Size | SHA-256 (Prefix) | Release Notes |",
        "| :--- | :--- | :--- | :--- | :--- | :--- |",
    ]

    for idx, rel in enumerate(published):
        tag = rel.get("tag_name", "")
        pub_date = (rel.get("published_at") or rel.get("created_at") or "")[:10]
        rel_url = rel.get("html_url", f"https://github.com/{REPO}/releases/tag/{tag}")
        apk_assets = [a for a in rel.get("assets", []) if a.get("name", "").endswith(".apk")]
        if apk_assets:
            asset = apk_assets[0]
            apk_name = asset["name"]
            apk_url = asset["browser_download_url"]
            size_str = fmt_size(asset.get("size", 0))
            digest = (asset.get("digest") or "").replace("sha256:", "")
            sha_short = f"`{digest[:16]}…`" if digest else "—"
            sha_full = f"`{digest}`" if digest else "See release notes"
            apk_cell = f"[`{apk_name}`]({apk_url})"
        else:
            apk_name = "—"
            apk_url = rel_url
            size_str = "—"
            sha_short = "—"
            sha_full = "—"
            apk_cell = "—"

        label = f"**`{tag}`** *(Latest)*" if idx == 0 else f"**`{tag}`**"
        rows.append(
            f"| {label} | `{pub_date}` | {apk_cell} | `{size_str}` | {sha_short} | [Notes]({rel_url}) |"
        )

        if idx == 0:
            latest_block = (
                "## Download Latest APK\n\n"
                f"> **PLAY `{tag}`** · Released `{pub_date}` · `{size_str}` · **Offline Library + Live Radio · Zero Ads**\n\n"
                f"- **Direct APK Download:** [`{apk_name}`]({apk_url})\n"
                f"- **Release Page:** [{rel_url.replace('https://', '')}]({rel_url})\n"
                "- **Package ID:** `com.playmusic63.offline` (`minSdk 24` / `targetSdk 35`)\n"
                f"- **SHA-256:** {sha_full}"
            )

    return latest_block, "\n".join(rows)


def replace_block(content, start_marker, end_marker, new_body):
    pattern = re.compile(
        rf"({re.escape(start_marker)}\n).*?(\n{re.escape(end_marker)})",
        re.DOTALL,
    )
    if not pattern.search(content):
        raise ValueError(f"Markers {start_marker} .. {end_marker} not found in {README_PATH}")
    return pattern.sub(rf"\1{new_body}\2", content, count=1)


def main():
    releases = fetch_releases()
    latest_block, table_block = build_sections(releases)
    if not latest_block:
        sys.exit(0)

    with open(README_PATH, "r", encoding="utf-8") as f:
        text = f.read()

    updated = replace_block(
        text, "<!-- LATEST_DOWNLOAD_START -->", "<!-- LATEST_DOWNLOAD_END -->", latest_block
    )
    updated = replace_block(
        updated, "<!-- RELEASES_TABLE_START -->", "<!-- RELEASES_TABLE_END -->", table_block
    )

    if updated != text:
        with open(README_PATH, "w", encoding="utf-8") as f:
            f.write(updated)
        print(f"Updated {README_PATH} successfully ({len(releases)} releases).")
    else:
        print(f"{README_PATH} is already up to date.")


if __name__ == "__main__":
    main()
