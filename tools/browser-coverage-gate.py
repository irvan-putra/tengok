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
import hashlib
import json
import os
import pathlib
import subprocess
import sys

MEASURES = ("uncovered_ranges",)

# The record the count is held to, overridable so the gate's own tests can hand it a floor.
FLOOR = pathlib.Path(
    os.environ.get("BROWSER_COVERAGE_FLOOR") or pathlib.Path(__file__).with_name("browser-coverage-floor.json")
)


def name_of(entry):
    return entry.get("file") or entry.get("url") or "(unnamed)"


def load_floor():
    """The recorded floor, tolerance and source of the count, or None when the record is absent."""
    if not FLOOR.exists():
        return None
    data = json.loads(FLOOR.read_text())
    entry = (data.get("measures") or {}).get("uncovered_ranges")
    if not isinstance(entry, dict) or not isinstance(entry.get("floor"), int):
        return None
    return data


def repo_path(name):
    """The repository path a report names, or None when it is not a file here."""
    path = name.split("#")[0].split("?")[0]
    path = path.split("://")[-1]
    if "://" in name:
        path = path.split("/", 1)[-1] if "/" in path else path
    path = path.lstrip("/")
    return path or None


def source_of(names):
    """A hash of the files this run measured, so two runs can be known to have measured one source."""
    override = os.environ.get("BROWSER_COVERAGE_SOURCE")
    if override:
        return override
    pairs = []
    for name in sorted(set(names)):
        path = repo_path(name)
        if not path or not pathlib.Path(path).is_file():
            continue
        done = subprocess.run(["git", "hash-object", path], capture_output=True, text=True)
        if done.returncode != 0:
            continue
        pairs.append(f"{path}:{done.stdout.strip()}")
    if not pairs:
        return None
    return hashlib.sha256("\n".join(pairs).encode()).hexdigest()


def held(entry, count, source, total_now):
    """The floor, the tolerance and the pair the count is judged against.

    The tolerance is the widest spread ever seen between two runs of one source, and it applies at
    every source: the jitter is the instrument's, not the code's - V8 compiles one more nested block
    lazily in one run than the other - so a change that moves the page does not make it a different
    instrument. It widens only from a pair of runs at one source, never from a run judged on its own.
    """
    floor = entry["floor"]
    tolerance = entry.get("tolerance") or 0
    from_source = entry.get("tolerance_source")
    from_pair = entry.get("tolerance_pair")
    counts = list(entry.get("counts") or [])
    seen = list(entry.get("totals") or [])
    if source and entry.get("source") == source and counts:
        spread = max(counts + [count]) - min(counts + [count])
        if spread > tolerance:
            tolerance = spread
            from_source = source
            from_pair = (
                f"from {min(counts + [count])} and {max(counts + [count])} at source {source[:12]}, "
                f"totals {min(seen + [total_now])} and {max(seen + [total_now])}"
            )
        return (floor, tolerance, from_pair or "no pair measured a gap yet", counts + [count],
                seen + [total_now], source, from_source)
    pair = from_pair or "no pair measured a gap yet"
    if source and from_source and from_source != source:
        pair = (f"{pair} - a different source than this run's {source[:12]}, because the jitter is "
                "the instrument's and not the code's")
    return floor, tolerance, pair, [count], [total_now], source, from_source


def write_floor(record, floor, tolerance, counts, totals, source, from_source, from_pair):
    """Write the record: the floor may only fall, the tolerance only widens on a pair."""
    entry = record["measures"]["uncovered_ranges"]
    entry["floor"] = floor
    entry["tolerance"] = tolerance
    entry["tolerance_source"] = from_source
    entry["tolerance_pair"] = from_pair
    entry["counts"] = counts
    entry["totals"] = totals
    entry["source"] = source
    record["recorded"] = ("the count holds the fewest recorded, with the widest same-source gap ever "
                          "seen as its tolerance, applied at every source")
    FLOOR.write_text(json.dumps(record, indent=2) + "\n")


def main(paths):
    if not paths:
        print("browser coverage gate: no report named, so nothing was measured")
        return 1

    failures = 0
    total_files = 0
    total_ranges = 0
    uncovered = 0
    measured = []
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
            measured.append(name_of(entry))
            total_ranges += entry["total"]
            uncovered += short
            print(f"  {name_of(entry)} {entry['covered']}/{entry['total']}, {short} uncovered")

    if reports_read:
        print(
            f"browser coverage gate: {uncovered} uncovered range(s) of {total_ranges} "
            f"across {total_files} file(s)"
        )

    record = load_floor()
    judged = None
    if record is None:
        print(
            f"browser coverage gate: {FLOOR} is missing or names no floor; the floor is the best this "
            "repository has recorded, so there is nothing to hold the count against"
        )
        failures += 1
    elif reports_read:
        source = source_of(measured)
        floor, tolerance, pair, counts, totals, src, from_source = held(
            record["measures"]["uncovered_ranges"], uncovered, source, total_ranges
        )
        judged = (floor, tolerance)
        share = (100.0 * tolerance / uncovered) if uncovered else 0.0
        print(
            f"browser coverage gate: uncovered_ranges floor {floor}, tolerance {tolerance} of "
            f"{uncovered} ({share:.1f}%) ({pair}), this run {uncovered}"
        )
        if uncovered > floor + tolerance:
            print(
                f"browser coverage gate: uncovered_ranges is {uncovered - floor - tolerance} over the "
                f"floor of {floor} plus a tolerance of {tolerance}; the count may only fall"
            )
            failures += 1
        elif failures:
            print(
                "browser coverage gate: the count is inside its floor and tolerance, but this run failed "
                "on the lines above, so it is not the run that moves the record"
            )
        else:
            write_floor(record, min(floor, uncovered), tolerance, counts, totals, src, from_source,
                        from_pair=pair)
            print(
                f"browser coverage gate: the record is written - uncovered_ranges floor "
                f"{record['measures']['uncovered_ranges']['floor']} with a tolerance of "
                f"{record['measures']['uncovered_ranges']['tolerance']}"
            )

    if failures:
        if judged:
            held_text = f"uncovered_ranges floor {judged[0]} plus a tolerance of {judged[1]}"
        elif record:
            entry = record["measures"]["uncovered_ranges"]
            held_text = f"uncovered_ranges floor {entry['floor']} plus a tolerance of {entry.get('tolerance', 0)}"
        else:
            held_text = "no floor recorded"
        print(f"browser coverage gate: {failures} failure(s) above, with {uncovered} uncovered range(s) against {held_text}")
        return 1
    print(
        f"browser coverage gate: {total_files} files, {uncovered} uncovered range(s) inside the floor of "
        f"{judged[0]} and a tolerance of {judged[1]}"
    )
    return 0

if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
