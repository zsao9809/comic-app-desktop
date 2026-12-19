#!/usr/bin/env python3
"""Summarizes source test declarations and JUnit XML results.

Used by GitHub Actions to publish per-edition test summaries and keep documentation
numbers from drifting away from the actual tree without requiring a local build.
"""
from __future__ import annotations

import argparse
import glob
import os
import sys
import xml.etree.ElementTree as ET


def count_source_tests(include_preview: bool) -> tuple[int, int, dict[str, int]]:
    patterns = ["src/test/kotlin/**/*.kt"]
    if include_preview:
        patterns.append("src/previewTest/kotlin/**/*.kt")
    test_files: list[str] = []
    for pattern in patterns:
        test_files.extend(glob.glob(pattern, recursive=True))
    test_files = sorted(set(test_files))

    total = 0
    classes = 0
    by_area: dict[str, int] = {}
    for path in test_files:
        with open(path, "r", encoding="utf-8") as handle:
            text = handle.read()
        count = text.count("@Test")
        if count == 0:
            continue
        total += count
        classes += 1
        rel = path.replace("\\", "/")
        if "/preview/sources/" in rel:
            area = "preview sources"
        elif "/preview/jm/" in rel or "/preview/demo/" in rel or "/preview/image/" in rel:
            area = "preview jm/demo"
        elif "/data/source/" in rel:
            area = "sources"
        elif "/core/reader/" in rel or "/ui/screens/reader/" in rel:
            area = "reader"
        elif "/data/download/" in rel or "/core/power/" in rel:
            area = "downloads & power"
        elif "/data/db/" in rel or "/data/backup/" in rel or "/data/settings/" in rel or "/data/update/" in rel:
            area = "storage & services"
        elif "/core/model/" in rel or "/core/" in rel:
            area = "core & paging"
        elif "/ui/" in rel:
            area = "ui"
        else:
            area = "other"
        by_area[area] = by_area.get(area, 0) + count
    return total, classes, by_area


def read_results(result_dir: str) -> tuple[int, int, int, int]:
    files = sorted(glob.glob(os.path.join(result_dir, "TEST-*.xml")))
    tests = failures = errors = skipped = 0
    for path in files:
        try:
            root = ET.parse(path).getroot()
        except ET.ParseError:
            continue
        tests += int(root.attrib.get("tests", 0))
        failures += int(root.attrib.get("failures", 0))
        errors += int(root.attrib.get("errors", 0))
        skipped += int(root.attrib.get("skipped", 0))
    return tests, failures, errors, skipped


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--label", default="", help="Edition label, e.g. Release edition")
    parser.add_argument("--output", default="build/test-summary.md")
    parser.add_argument("--result-dir", default="build/test-results/test")
    parser.add_argument("--include-preview", action="store_true")
    args = parser.parse_args()

    declared, classes, by_area = count_source_tests(args.include_preview)
    tests, failures, errors, skipped = read_results(args.result_dir)
    heading = f"## Test summary — {args.label}" if args.label else "## Test summary"
    lines = [
        heading,
        "",
        f"- Declared `@Test` cases in source: **{declared}** across **{classes}** test classes",
        f"- Executed by JUnit XML report: **{tests}** tests, **{failures}** failures, **{errors}** errors, **{skipped}** skipped",
    ]
    if by_area:
        lines.append("- By area: " + ", ".join(f"{name} {count}" for name, count in sorted(by_area.items())))
    text = "\n".join(lines) + "\n"
    out_dir = os.path.dirname(os.path.abspath(args.output))
    if out_dir:
        os.makedirs(out_dir, exist_ok=True)
    with open(args.output, "w", encoding="utf-8") as handle:
        handle.write(text)
    print(text)
    if failures or errors:
        return 1
    if tests == 0:
        print("No JUnit XML results were produced.", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
