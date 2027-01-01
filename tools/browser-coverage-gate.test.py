#!/usr/bin/env python3
"""The gate's own rules, tested like code.

The rules are easy to get wrong in the same direction - a count that moves without a measurement,
a floor that passes free because the file is missing - so they are pinned here rather than trusted
to a careful reading.
"""
import json
import os
import pathlib
import subprocess
import sys
import tempfile

GATE = pathlib.Path(__file__).with_name("browser-coverage-gate.py")
checks = 0


def check(name, fn):
    fn()
    global checks
    checks += 1
    print(f"PASS {name}")


def run(report, floor=0, floor_file=True, name="coverage-browser.json", tolerance=0, rec_source=None,
        source="s1"):
    """Run the gate over a report and a floor, both written fresh for the case."""
    work = pathlib.Path(tempfile.mkdtemp())
    path = work / name
    if report is not None:
        path.write_text(json.dumps(report))
    floor_path = work / "floor.json"
    if floor_file:
        counts = [floor] if not tolerance else [floor, floor + tolerance]
        floor_path.write_text(json.dumps({"measures": {"uncovered_ranges": {
            "floor": floor, "tolerance": tolerance, "counts": counts, "totals": [1] * len(counts),
            "source": rec_source,
            "tolerance_source": rec_source if tolerance else None,
            "tolerance_pair": (f"from {floor} and {floor + tolerance} at source {rec_source}, totals 1 and 1"
                               if tolerance else "no pair measured a gap yet")}},
            "about": "a case", "rule": "a case"}))
    env = dict(os.environ, BROWSER_COVERAGE_FLOOR=str(floor_path), BROWSER_COVERAGE_SOURCE=source)
    done = subprocess.run(
        [sys.executable, str(GATE), str(path)], capture_output=True, text=True, env=env
    )
    return done.returncode, done.stdout + done.stderr, floor_path


def report(short):
    """A report whose files carry exactly `short` uncovered ranges between them."""
    files = []
    for i, s in enumerate(short):
        files.append({"file": f"/docs/js/f{i}.js", "covered": 10, "total": 10 + s})
    return {"files": files}


# The count is ranges, not files: two files short by one range each is two, not one.
def the_count_is_ranges_not_files():
    code, out, _ = run(report([1, 1]), floor=2)
    assert code == 0, f"two uncovered ranges at a floor of two pass: {code} {out}"
    assert "2 uncovered range(s) of 22 across 2 file(s)" in out, out
    assert "uncovered_ranges floor 2, tolerance 0 of 2" in out, out


# One more uncovered range than the floor is the failure the floor exists for, and the line says
# both numbers and the difference.
def one_more_than_the_floor_fails():
    code, out, floor_path = run(report([1, 1, 1]), floor=2)
    assert code == 1, f"a run above the floor has to fail: {code} {out}"
    assert "uncovered_ranges floor 2, tolerance 0 of 3" in out, out
    assert "uncovered_ranges is 1 over the floor of 2 plus a tolerance of 0" in out, out
    assert json.loads(floor_path.read_text())["measures"]["uncovered_ranges"]["floor"] == 2, "a failing run moved the record"


# Fewer than the floor lowers it, and the gate writes the number itself: a record nobody writes is
# a record that never moves.
def a_run_under_the_floor_lowers_it():
    code, out, floor_path = run(report([1]), floor=5)
    assert code == 0, f"a run under the floor has to pass: {code} {out}"
    assert "the record is written - uncovered_ranges floor 1" in out, out
    written = json.loads(floor_path.read_text())
    assert written["measures"]["uncovered_ranges"]["floor"] == 1, f"the floor was not written: {written}"
    assert written["about"] == "a case", "the file's own account of itself was lost"


# A run that failed on another line does not move the record, even with fewer uncovered ranges.
def a_failed_run_does_not_lower_the_floor():
    code, out, floor_path = run(None, floor=5)
    assert code == 1, f"a missing report has to fail: {code} {out}"
    assert "is missing" in out, out
    assert json.loads(floor_path.read_text())["measures"]["uncovered_ranges"]["floor"] == 5, "a failed run moved the record"


# A report that names no files measured nothing, and is a failure rather than a zero.
def a_report_with_no_files_fails():
    code, out, _ = run({"files": []}, floor=0)
    assert code == 1, f"a report with no files has to fail: {code} {out}"
    assert "names no files" in out, out


# A floor that is not there is a failure, not a free pass: the count has nothing to be held to, and
# a gate that cannot say what it holds is not a gate.
def a_missing_floor_fails():
    code, out, _ = run(report([0]), floor_file=False)
    assert code == 1, f"a missing floor has to fail: {code} {out}"
    assert "names no floor" in out, out


# A fully covered run prints the floor it now holds and passes.
def a_fully_covered_run_passes_at_zero():
    code, out, floor_path = run(report([0]), floor=0)
    assert code == 0, f"{code} {out}"
    assert "uncovered_ranges floor 0, tolerance 0 of 0" in out, out
    assert "0 uncovered range(s) inside the floor of 0 and a tolerance of 0" in out, out
    assert json.loads(floor_path.read_text())["measures"]["uncovered_ranges"]["floor"] == 0, "a run at the floor moved the record"


check("the count is ranges, not files", the_count_is_ranges_not_files)
check("one more than the floor fails", one_more_than_the_floor_fails)
check("a run under the floor lowers it", a_run_under_the_floor_lowers_it)
check("a failed run does not lower the floor", a_failed_run_does_not_lower_the_floor)
check("a report with no files fails", a_report_with_no_files_fails)
check("a missing floor fails", a_missing_floor_fails)
# A run inside a measured tolerance passes and prints the pair; one more than floor plus tolerance
# fails, at a source the tolerance did not come from.
def a_run_inside_the_tolerance_passes():
    code, out, _ = run(report([1, 1, 1]), floor=2, tolerance=1, rec_source="s1")
    assert code == 0, f"{code} {out}"
    assert "uncovered_ranges floor 2, tolerance 1 of 3" in out, out
    assert "(from 2 and 3 at source s1" in out, out


def one_more_than_floor_plus_tolerance_fails():
    code, out, _ = run(report([1, 1, 1, 1]), floor=2, tolerance=1, rec_source="s1", source="s2")
    assert code == 1, f"{code} {out}"
    assert "uncovered_ranges is 1 over the floor of 2 plus a tolerance of 1" in out, out
    assert "a different source than this run's s2" in out, out


check("a fully covered run passes at zero", a_fully_covered_run_passes_at_zero)
check("a run inside the tolerance passes", a_run_inside_the_tolerance_passes)
check("one more than floor plus tolerance fails", one_more_than_floor_plus_tolerance_fails)

print(f"browser-coverage-gate: {checks} checks passed")
