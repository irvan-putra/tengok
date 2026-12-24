#!/usr/bin/env python3
"""Coverage ratchet over the JVM unit-test JaCoCo report.

Why both a ratchet and a 100% rule
----------------------------------
The target is 100% instructions, branches, functions and lines, with no exclusions and no ignore
list. The suite does not reach it yet, so the gate is red until it does: it records the floor and
refuses to let any file drop below it while the remaining work closes the gap.

The ratchet is what makes the 100% rule survive the next change. Every file's covered count is
recorded, and a run fails when any file covers fewer than its record or covers nothing at all -
except where a fall is the arithmetic of deleting unreachable code, which the next section pins
down.
Coverage can only go up, and the end state stays 1.0 rather than a lower bar someone picked once.

Per file, not only the total: a total alone lets a new file at zero hide behind a file that
improved. Each source file is checked against its own recorded figure, so a new file starts at its
real number (and fails if that number is zero) instead of disappearing into an average.

A file that shrank is not a file that regressed
-----------------------------------------------
Deleting code that no test could reach takes covered instructions with it: the file's covered count
falls while nothing about the project gets worse. Counting that as a regression would make the
ratchet refuse the very deletion the 100% rule asks for. So the record keeps each file's total
beside its covered count, and a fall is forgiven only when both of these hold:

  * the file's total did not grow, and
  * the file's missed count (total minus covered) did not rise.

A file whose total is missing from the record keeps the strict reading, because nothing can then
tell a deletion from a loss. Everything else stays as it was: no file may be excluded, a file at
zero still fails, the four measures are still all required, and a rise in missed instructions or
branches still fails the gate even when the covered count went up. The rule is one line of
arithmetic on purpose; `tools/test_coverage_ratchet.py` fails if a baseline is ever accepted while a
file's missed count went up.

Raising the baseline
--------------------
`--update` rewrites the baseline from the report it just read. It only ever raises a figure, and
it re-records each file's total alongside its covered count so the shrank-or-regressed test above
can be made. A run that comes in lower is a regression, and recording it would be the same as
lowering the gate.
`--force` exists for the one legitimate case - a source file was deleted or renamed and its entry
has to go - and it is meant to be used by hand, with the deletion in the same commit.
`--print-baseline` writes nothing and prints the JSON, for the run that has to hand the numbers
back to a person.

Both counters, the same way
---------------------------
Lines are not the whole story: a file can keep every line covered while losing the branches inside
those lines, and a test that stops taking one side of an if is exactly that. So the covered branch
count is recorded and ratcheted beside the line count, per file and in total, with the same three
failures: below its record, at zero, or above the record without the baseline following.

Which files are counted
-----------------------
Only source files this repository writes. JaCoCo attributes inlined library code to the library's
own source file: a Compose or Kotlin stdlib inline function compiled into one of our classes shows
up in the report as LazyDsl.kt or _Collections.kt, inside one of our packages, and no file of that
name exists in this repository. Those bodies are not this repository's code and no test here can
reach them, so they are not counted. This is not an exclusion of anything we wrote: every source
file under app/src/main/java and app/src/debug/java is counted, all of it, with nothing left out,
and a file the repo adds is counted from its first run. The debug source set is in scope because it
ships in the debug APK and writes real files; a screen that is only reachable in a debug build is
still code this repository wrote and still runs on a JVM. The skipped names are printed on every run, so the scope is visible
rather than assumed.

The check also fails when the report is ABOVE the record. A ratchet that only refuses to go down
is a floor, not a ratchet: it can sit still while coverage climbs and then wave through a later
drop back to the old floor. So a run that covers more lines than the baseline records is red until
the baseline is raised with `--update` and committed in the same change. That is what makes "only
ever up" true instead of remembered.

Usage
-----
    python3 tools/coverage-ratchet.py                  # check (CI)
    python3 tools/coverage-ratchet.py --update         # raise the baseline
    python3 tools/coverage-ratchet.py --print-baseline # show the JSON, write nothing

It is build tooling for the Android half of the repository: the Python under tools/ is checked by
the root workflow, not here.
"""

import argparse
import json
import os
import sys
import xml.etree.ElementTree as ET

DEFAULT_REPORT = (
    "app/build/reports/jacoco/jacocoTestReport/jacocoTestReport.xml"
)
DEFAULT_BASELINE = "tools/coverage-baseline.json"
DEFAULT_EXCEPTIONS = "tools/coverage-exceptions.json"

# The four measures the gate covers. Every one of them is ratcheted per file and in total, and a
# measure missing from either the report or the baseline fails the check: the gate's scope can only
# grow, never shrink silently.
MEASURES = (
    ("INSTRUCTION", "instructions"),
    ("BRANCH", "branches"),
    ("METHOD", "functions"),
    ("LINE", "lines"),
)


SOURCE_ROOTS = ("app/src/main/java", "app/src/debug/java")

# No file here is named as device-only: every source file under app/src/main/java and
# app/src/debug/java runs on a JVM under Robolectric. A file that cannot run on a JVM is a file whose logic needs a seam, not an entry in
# this list.
NATIVE_ONLY = ()


def native_only(pkg_name, file_name):
    """True for a file that needs the phone itself: its native library, or its camera."""
    return (pkg_name + "/" + file_name) in NATIVE_ONLY


def own_source(pkg_name, file_name):
    """True when this repository has that source file under its own source tree."""
    return any(
        os.path.exists(os.path.join(root, pkg_name, file_name)) for root in SOURCE_ROOTS
    )


def read_report(path):
    """Covered and total counts for each measure, per source file and for the whole run.

    Files the repository does not have are reported back as skipped, not silently dropped: they
    are inlined library bodies JaCoCo names after the library's own source file.
    """
    root = ET.parse(path).getroot()
    skipped = []
    native = []
    uncovered = {}
    covered = {label: {} for _, label in MEASURES}
    file_totals = {label: {} for _, label in MEASURES}
    totals = {label: (0, 0) for _, label in MEASURES}
    seen = set()
    for pkg in root.iter("package"):
        pkg_name = pkg.get("name", "")
        for sf in pkg.iter("sourcefile"):
            if not own_source(pkg_name, sf.get("name", "")):
                skipped.append(pkg_name + "/" + sf.get("name", ""))
                continue
            if native_only(pkg_name, sf.get("name", "")):
                native.append(pkg_name + "/" + sf.get("name", ""))
                continue
            counts = {}
            for c in sf:
                kind = c.get("type")
                if kind in dict(MEASURES):
                    counts[kind] = (
                        int(c.get("missed") or 0),
                        int(c.get("covered") or 0),
                    )
            key = pkg_name + "/" + sf.get("name")
            # A line with any instruction or branch still missed is a gap, whether or not the
            # rest of the line ran: a partly taken if is exactly what a reasoned exception is for.
            uncovered[key] = {
                int(line.get("nr"))
                for line in sf.iter("line")
                if int(line.get("mi") or 0) or int(line.get("mb") or 0)
            }
            for kind, label in MEASURES:
                if kind not in counts:
                    continue
                seen.add(label)
                # A file with no instances of a measure carries no counter for it; it is not a
                # file at zero. Only a file that has them and covers none is.
                if sum(counts[kind]) > 0:
                    covered[label][key] = counts[kind][1]
                    file_totals[label][key] = sum(counts[kind])
    # The totals are the sum of the files this repository writes, not the report's own totals: the
    # report's include the inlined library bodies skipped above, and a gate at 100% of a number that
    # includes code nobody here wrote could never be met honestly.
    for kind, label in MEASURES:
        missed = 0
        reached = 0
        for pkg in root.iter("package"):
            pkg_name = pkg.get("name", "")
            for sf in pkg.iter("sourcefile"):
                if not own_source(pkg_name, sf.get("name", "")):
                    continue
                if native_only(pkg_name, sf.get("name", "")):
                    continue
                for c in sf:
                    if c.get("type") == kind:
                        missed += int(c.get("missed") or 0)
                        reached += int(c.get("covered") or 0)
        totals[label] = (missed, reached)
    return covered, totals, file_totals, seen, skipped, native, uncovered


def baseline_json(covered, totals, file_totals):
    """The record: covered and total per file, so a file that shrank can be told from one that lost
    coverage. A file whose code was deleted has fewer covered instructions and fewer instructions,
    and that is not a regression; a file that lost coverage kept its total."""
    return (
        json.dumps(
            {
                "totals": {label: totals[label][1] for _, label in MEASURES},
                "files": {
                    label: {
                        name: {
                            "covered": value,
                            "total": file_totals[label].get(name, value),
                        }
                        for name, value in sorted(covered[label].items())
                    }
                    for _, label in MEASURES
                },
            },
            indent=1,
        )
        + "\n"
    )


def known_exceptions(path, uncovered):
    """Named exceptions, each with its reason, checked for rot.

    A line no test can reach is still a gap, so it stays in the count and the gate stays red until
    it is closed. What this records is the decision: which gaps are deliberate, why, and when. An
    entry whose lines are now all covered is stale and fails the run, so the list cannot quietly
    fill with leftovers.
    """
    if not os.path.exists(path):
        return [], []
    with open(path) as fh:
        entries = json.load(fh).get("exceptions", [])
    live = []
    stale = []
    for e in entries:
        lines = set(e.get("lines", []))
        left = sorted(lines & uncovered.get(e.get("file", ""), set()))
        if left:
            live.append((e, left))
        else:
            stale.append(e)
    return live, stale


def shortfalls(totals):
    """Every measure that is not fully covered, and by how much.

    The ratchet alone compares covered counts, so code added without a test - covered stays put, the
    total rises - would slip through it. This is the other half of the same rule: all four measures
    at 100%, no exclusions and no ignore lists, so new code arrives with its test or not at all.
    """
    out = []
    for _, label in MEASURES:
        missed, reached = totals[label]
        if missed:
            out.append(f"{label}: {missed} of {missed + reached} not covered")
    return out


def compare(now, now_total, record, recorded_total, label, totals_now=None):
    """What fell below its record, and what rose without the record following.

    A file may cover fewer instructions than its record and still be fine: deleting code that could
    not run takes covered instructions with it, and that is not a regression. What makes it a
    regression is missed code going up. So a fall is forgiven only when the file's total is in the
    record and its missed count did not rise; a file whose total is not recorded keeps the strict
    reading, because nothing here can tell the two cases apart.
    """
    fell = []
    behind = []
    totals_now = totals_now or {}
    for name in sorted(now):
        value = now[name]
        raw = record.get(name)
        if isinstance(raw, dict):
            recorded_covered = raw.get("covered")
            entry_total = raw.get("total")
        else:
            recorded_covered = raw
            entry_total = None
        if value == 0:
            fell.append(f"{name}: 0 covered {label}")
        elif recorded_covered is not None and value < recorded_covered:
            now_total_file = totals_now.get(name)
            shrank = (
                entry_total is not None
                and now_total_file is not None
                and now_total_file <= entry_total
                and (now_total_file - value) <= (entry_total - recorded_covered)
            )
            if not shrank:
                fell.append(f"{name}: {recorded_covered} -> {value} covered {label}")
    if now_total < recorded_total:
        fell.append(f"total: {recorded_total} -> {now_total} covered {label}")

    for name in sorted(now):
        value = now[name]
        raw = record.get(name)
        was = raw.get("covered") if isinstance(raw, dict) else raw
        if raw is None:
            behind.append(f"{name}: not in the baseline ({value} covered {label})")
        elif was is not None and value > was:
            behind.append(f"{name}: {was} -> {value} covered {label}")
    if now_total > recorded_total:
        behind.append(f"total: {recorded_total} -> {now_total} covered {label}")
    return fell, behind


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--report", default=DEFAULT_REPORT)
    ap.add_argument("--baseline", default=DEFAULT_BASELINE)
    ap.add_argument("--update", action="store_true")
    ap.add_argument("--force", action="store_true")
    ap.add_argument("--print-baseline", action="store_true")
    args = ap.parse_args()

    if not os.path.exists(args.report):
        print(
            f"no merged report at {args.report}: the device step produced nothing to check"
        )
        return 1
    covered, totals, file_totals, seen, skipped, native, uncovered = read_report(args.report)
    if native:
        print(
            "covered on a device, not in a JVM test: " + ", ".join(sorted(native))
        )
    if skipped:
        print(
            "not this repository's code, so not counted (inlined library bodies): "
            + ", ".join(sorted(skipped))
        )
    missing = [label for _, label in MEASURES if label not in seen]
    if missing:
        print(
            "the report has no " + ", ".join(missing) + " measure: the gate lost part of its scope"
        )
        return 1

    if args.print_baseline:
        sys.stdout.write(baseline_json(covered, totals, file_totals))
        return 0

    if args.update:
        try:
            with open(args.baseline) as fh:
                old = json.load(fh)
        except FileNotFoundError:
            old = {"totals": {}, "files": {}}
        old_totals = old.get("totals", {})
        old_files = old.get("files", {})
        absent = [label for _, label in MEASURES if label not in old_totals]
        if absent:
            print(
                "the baseline has no "
                + ", ".join(absent)
                + " record: the gate's scope cannot shrink, so this is a failure, not an update"
            )
            return 1
        fell = []
        for _, label in MEASURES:
            measure_fell, _ = compare(
                covered[label],
                totals[label][1],
                old_files.get(label, {}),
                old_totals[label],
                label,
                file_totals[label],
            )
            fell += measure_fell
        gone = [n for n in old_files.get("lines", {}) if n not in covered["lines"]]
        if (fell or gone) and not args.force:
            for message in fell:
                print(f"refusing to lower {message}")
            for name in gone:
                print(
                    f"{name} is gone from the report; --force if it was deleted on purpose"
                )
            print(
                "A ratchet only goes up. Fix the regression, or use --force for a deletion."
            )
            return 1
        short = shortfalls(totals)
        if short:
            print("refusing to record a baseline that is not fully covered:")
            for message in short:
                print("  " + message)
            print(
                "The record may only ever say 100% of what exists: write the test, or delete the "
                "code a test cannot reach."
            )
            return 1
        with open(args.baseline, "w") as fh:
            fh.write(baseline_json(covered, totals, file_totals))
        print(
            "baseline written: "
            + ", ".join(
                f"{totals[label][1]}/{sum(totals[label])} {label}" for _, label in MEASURES
            )
            + f", {len(covered['lines'])} files"
        )
        return 0

    try:
        with open(args.baseline) as fh:
            base = json.load(fh)
    except FileNotFoundError:
        print(f"no baseline at {args.baseline}: run with --update once, deliberately")
        return 1
    base_totals = base.get("totals", {})
    base_files = base.get("files", {})
    absent = [label for _, label in MEASURES if label not in base_totals]
    if absent:
        print(
            "the baseline has no "
            + ", ".join(absent)
            + " record: the gate's scope cannot shrink, so this run fails until it is recorded"
        )
        return 1

    fell = []
    behind = []
    for _, label in MEASURES:
        measure_fell, measure_behind = compare(
            covered[label],
            totals[label][1],
            base_files.get(label, {}),
            base_totals[label],
            label,
            file_totals[label],
        )
        fell += measure_fell
        behind += measure_behind

    summary = ", ".join(
        f"{totals[label][1]}/{sum(totals[label])} {label}" for _, label in MEASURES
    )
    short = shortfalls(totals)
    live, stale = known_exceptions(DEFAULT_EXCEPTIONS, uncovered)
    if live:
        print(
            f"known exceptions, kept in the count on purpose ({len(live)}):"
        )
        for e, left in live:
            print(f"  {e['file']}:{','.join(str(n) for n in left)} - {e['reason']}")
    if stale:
        print("stale exceptions: these lines are covered now, so the entry has to go")
        for e in stale:
            print(f"  {e['file']} {e.get('lines')} - {e.get('reason', '')}")
        return 1
    # A fall is checked before the shortfall, because the shortfall is where this
    # gate spends today: it returns first, so a file that drops while the suite is
    # below 100% would never be named - a gate that only speaks at the finish line.
    if fell:
        print(f"coverage ratchet FAILED ({summary} now, against the record)")
        for message in fell:
            print("  " + message)
        print("Nothing may drop and nothing may sit at zero. Raise it, do not lower the gate.")
        return 1
    if short:
        print(f"coverage gate FAILED ({summary} now): not every measure is fully covered")
        for message in short:
            print("  " + message)
        print(
            "All four measures are required at 100%, with no exclusions and no ignore lists: "
            "write the test, or delete the code a test cannot reach."
        )
        return 1
    if fell:
        print(f"coverage ratchet FAILED ({summary} now, against the record)")
        for message in fell:
            print("  " + message)
        print("Nothing may drop and nothing may sit at zero. Raise it, do not lower the gate.")
        return 1
    if behind:
        print(f"coverage ratchet did not rise ({summary} now, against the record)")
        for message in behind:
            print("  " + message)
        print(
            "Coverage went up and the record did not follow. Run "
            "tools/coverage-ratchet.py --update and commit "
            "tools/coverage-baseline.json in the same change."
        )
        return 1

    print(
        f"coverage ratchet ok: {summary}, {len(covered['lines'])} files, "
        "every measure at or above its record"
    )
    return 0


if __name__ == "__main__":
    sys.exit(main())
