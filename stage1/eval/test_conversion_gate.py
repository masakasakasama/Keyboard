import contextlib
import io
import unittest

import conversion_gate as gate


class ConversionGateTest(unittest.TestCase):
    def setUp(self):
        self.cases = gate.casual_cases(gate.HERE / "casual.tsv")
        self.commands, self.predictions, self.conversions, self.checks, self.samples = (
            gate.prepare(self.cases)
        )
        self.results = [(100_000, {}) for _ in self.commands]
        for (_, expected), prediction, conversion in zip(
            self.cases, self.predictions, self.conversions, strict=True
        ):
            self.results[prediction] = (100_000, {"cands": [expected[0]]})
            self.results[conversion] = (100_000, {"preedit": [["", expected[0]]]})
        for index, (_, expected) in self.checks:
            self.results[index] = (100_000, {"auto": expected})

    def assess(self):
        with contextlib.redirect_stdout(io.StringIO()):
            return gate.assess(
                self.cases, self.results, self.predictions, self.conversions,
                self.checks, self.samples,
            )

    def test_passing_workload(self):
        self.assertEqual(self.assess(), [])
        self.assertEqual(self.commands[self.predictions[0]], "ja\ttype\tさわんなよ")

    def test_rejects_lost_candidates_and_correction(self):
        for index in self.predictions:
            self.results[index] = (100_000, {"cands": []})
        for index in self.conversions:
            self.results[index] = (100_000, {"preedit": []})
        self.results[self.checks[0][0]] = (100_000, {"auto": ""})
        failures = self.assess()
        self.assertEqual(len(failures), 4)
        self.assertTrue(any("top three" in failure for failure in failures))
        self.assertIn("teh: expected the, got teh", failures)

    def test_ignores_one_slow_round_but_rejects_persistent_slowdown(self):
        for index, _ in self.samples["en"][0]:
            self.results[index] = (50_000_000, {})
        self.assertEqual(self.assess(), [])
        for index, _ in self.samples["en"][1]:
            self.results[index] = (50_000_000, {})
        self.assertEqual(len(self.assess()), 1)
        self.assertIn("en CPU", self.assess()[0])

    def test_rejects_incomplete_or_failed_native_output(self):
        with self.assertRaisesRegex(ValueError, "returned 0 of 1"):
            gate.parse_output("", ["ja\tnew"])
        with self.assertRaisesRegex(ValueError, "load"):
            gate.parse_output('100000\t{"error":"load"}\n', ["ja\tfixdata"])


if __name__ == "__main__":
    unittest.main()
