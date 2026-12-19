#!/usr/bin/env python3
"""Summarizes source test declarations and JUnit XML results.

Used by GitHub Actions to publish a test summary and keep documentation numbers
from drifting away from the actual tree without requiring a local build.
"""
from __future__ import annotations

import glob
import os
import sys
import xml.etree.ElementTree as ET


def count_source_tests() -> tuple[int, int, dict[str, int]]:
    test_files = sorted(glob.glob("src/test/kotlin/**/*.kt", recursive=True))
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
        if "/data/source/" in rel:
            area = "sources"
        elif "/core/reader/" in rel:
            area = "reader logic"
        elif "/data/download/" in rel or "/core/power/" in rel:
            area = "downloads & power"
        elif "/data/db/" in rel or "/data/backup/" in rel or "/data/settings/" in rel:
            area = "storage & backup"
        elif "/core/model/" in rel:
            area = "models & paging"
        else:
            area = "other"
        by_area[area] = by_area.get(area, 0) + count
    return total, classes, by_area


def read_results() -> tuple[int, int, int, int]:
    files = sorted(glob.glob("build/test-results/test/TEST-*.xml"))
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
    declared, classes, by_area = count_source_tests()
    tests, failures, errors, skipped = read_results()
    lines = [
        "## Test summary",
        "",
        f"- Declared `@Test` cases in source: **{declared}** across **{classes}** test classes",
        f"- Executed by JUnit XML report: **{tests}** tests, **{failures}** failures, **{errors}** errors, **{skipped}** skipped",
    ]
    if by_area:
        lines.append("- By area: " + ", ".join(f"{name} {count}" for name, count in sorted(by_area.items())))
    text = "\n".join(lines) + "\n"
    os.makedirs("build", exist_ok=True)
    with open("build/test-summary.md", "w", encoding="utf-8") as handle:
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
