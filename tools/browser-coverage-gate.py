#!/usr/bin/env python3
"""Hold the browser figure to the best this repository has recorded.

The figure per file is the thing to read. V8 records coverage only for the functions a page
entered, so a total is not comparable across changes; what is comparable is a file against itself.

The gate counts the ranges no pass covered - a file's `total` minus its `covered`, summed over the
report - and holds that count to the floor in tools/browser-coverage-floor.json, which is the
fewest uncovered ranges this repository has ever recorded and may only fall (Irvan, 31 December
2026: a gate holds the best a repository has recorded and may only rise).

- a run with more uncovered ranges than the floor fails, and prints both numbers;
- a run with fewer lowers the floor, and this gate writes the new number, so the record moves with
  the run that earned it;
- a run at the floor passes.

Counting ranges rather than files is the point: a file-count floor cannot move until a whole file
is complete, and a file that gained coverage and then lost it again would leave the count unchanged
and the regression unseen. A range count moves with every range covered and catches every range
lost.

Every run prints the floor and this run's count. A run that failed on another line - a missing
report, a report that names nothing - does not move the floor: it prints that it is not the run
that moves the record.

A missing report is a failure rather than "not measured yet".

    python3 tools/browser-coverage-gate.py coverage-browser.json [more reports...]
"""
import json
import os
import pathlib
import sys

# The record the count is held to, overridable so the gate's own tests can hand it a floor.
FLOOR = pathlib.Path(
    os.environ.get("BROWSER_COVERAGE_FLOOR") or pathlib.Path(__file__).with_name("browser-coverage-floor.json")
)


def name_of(entry):
    return entry.get("file") or entry.get("url") or "(unnamed)"


def load_floor():
    """The fewest uncovered ranges recorded, or None when the record is not there to hold."""
    if not FLOOR.exists():
        return None
    data = json.loads(FLOOR.read_text())
    floor = data.get("floor")
    return floor if isinstance(floor, int) and floor >= 0 else None


def write_floor(floor, was):
    """Lower the record to this run's count, keeping the file's own account of what it is."""
    data = json.loads(FLOOR.read_text())
    data["floor"] = floor
    data["recorded"] = f"{was} uncovered range(s) until a run measured {floor}; this file may only fall"
    FLOOR.write_text(json.dumps(data, indent=2) + "\n")


def main(paths):
    if not paths:
        print("browser coverage gate: no report named, so nothing was measured")
        return 1

    failures = 0
    total_files = 0
    total_ranges = 0
    uncovered = 0
    reports_read = 0
    for raw in paths:
        path = pathlib.Path(raw)
        if not path.exists():
            print(f"browser coverage gate: {path} is missing; the run that writes it did not")
            failures += 1
            continue
        report = json.loads(path.read_text())
        files = report.get("files") or []
        if not files:
            print(f"browser coverage gate: {path} names no files, so it measured nothing")
            failures += 1
            continue
        total_files += len(files)
        reports_read += 1
        print(f"{path}:")
        for entry in files:
            short = entry["total"] - entry["covered"]
            total_ranges += entry["total"]
            uncovered += short
            print(f"  {name_of(entry)} {entry['covered']}/{entry['total']}, {short} uncovered")

    if reports_read:
        print(
            f"browser coverage gate: {uncovered} uncovered range(s) of {total_ranges} "
            f"across {total_files} file(s)"
        )

    floor = load_floor()
    if floor is None:
        print(
            f"browser coverage gate: {FLOOR} is missing or names no floor; the floor is the best this "
            "repository has recorded, so there is nothing to hold the count against"
        )
        failures += 1
    elif reports_read:
        print(f"browser coverage gate: floor {floor} uncovered range(s), this run {uncovered}")
        if uncovered > floor:
            print(
                f"browser coverage gate: {uncovered} uncovered range(s) is {uncovered - floor} more than "
                f"the floor of {floor}; the count may only fall"
            )
            failures += 1
        elif uncovered < floor and failures == 0:
            write_floor(uncovered, floor)
            print(
                f"browser coverage gate: the floor falls from {floor} to {uncovered} uncovered range(s), "
                f"written to {FLOOR}"
            )
            floor = uncovered
        elif uncovered < floor:
            print(
                f"browser coverage gate: {uncovered} uncovered range(s) is under the floor of {floor}, but "
                "this run failed on the lines above, so it is not the run that moves the record"
            )

    if failures:
        held = "no floor recorded" if floor is None else f"a floor of {floor}"
        print(f"browser coverage gate: {failures} failure(s) above, with {uncovered} uncovered range(s) against {held}")
        return 1
    print(
        f"browser coverage gate: {total_files} files, {uncovered} uncovered range(s) inside the floor of {floor}"
    )
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
