"""Writes a table of JUnit results to the workflow run summary."""
import glob
import os
import xml.etree.ElementTree as ET

rows, total, failed = [], 0, 0
for path in sorted(glob.glob("app/build/test-results/**/*.xml", recursive=True)):
    s = ET.parse(path).getroot()
    n = int(s.get("tests", 0))
    bad = int(s.get("failures", 0)) + int(s.get("errors", 0))
    total, failed = total + n, failed + bad
    rows.append(f"| {'❌' if bad else '✅'} | `{s.get('name', '').split('.')[-1]}` | {n} | {bad} | {float(s.get('time', 0)):.1f} s |")

out = ["## Unit-Tests", "", f"**{total - failed} of {total} passed**", "",
       "| | Class | Tests | Failures | Time |", "|---|---|---|---|---|", *rows]
with open(os.environ.get("GITHUB_STEP_SUMMARY", "/dev/stdout"), "a", encoding="utf-8") as fh:
    fh.write("\n".join(out) + "\n")
