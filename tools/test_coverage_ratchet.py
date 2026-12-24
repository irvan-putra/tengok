#!/usr/bin/env python3
"""The rule that lets a file shrink without counting as a regression.

Run with: python3 tools/test_coverage_ratchet.py

Deleting code that could not run takes covered instructions with it, so the covered count falls
while nothing gets worse. The ratchet forgives that only when the file's own total is in the record
and its missed count did not rise. The last test here is the one that matters most: a baseline must
never be accepted while a file's missed count went up.
"""

import importlib.util
import os
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
spec = importlib.util.spec_from_file_location(
    "coverage_ratchet", os.path.join(HERE, "coverage-ratchet.py")
)
ratchet = importlib.util.module_from_spec(spec)
spec.loader.exec_module(ratchet)


class ShrunkenFile(unittest.TestCase):
    def test_deleted_code_is_not_a_regression(self):
        fell, _ = ratchet.compare(
            {"A.java": 675}, 679, {"A.java": {"covered": 679, "total": 679}}, 679,
            "instructions", {"A.java": 675},
        )
        self.assertEqual([], fell)

    def test_a_file_that_lost_coverage_is_a_regression(self):
        # The total grew to 680 while the covered count fell to 675: five instructions went from
        # covered to missed, which is exactly what the gate exists to catch.
        fell, _ = ratchet.compare(
            {"A.java": 675}, 679, {"A.java": {"covered": 679, "total": 679}}, 679,
            "instructions", {"A.java": 680},
        )
        self.assertEqual(["A.java: 679 -> 675 covered instructions"], fell)

    def test_a_file_whose_total_is_not_recorded_keeps_the_strict_reading(self):
        fell, _ = ratchet.compare({"A.java": 675}, 679, {"A.java": 679}, 679, "instructions", {"A.java": 675})
        self.assertEqual(["A.java: 679 -> 675 covered instructions"], fell)

    def test_a_file_at_zero_still_fails(self):
        fell, _ = ratchet.compare({"A.java": 0}, 10, {"A.java": {"covered": 0, "total": 10}}, 10, "instructions", {"A.java": 10})
        self.assertIn("A.java: 0 covered instructions", fell)


if __name__ == "__main__":
    unittest.main()
