"""Check the release engine and bundled dictionaries on the CI host.

Run with Java 21 and pass the host JNI library and assets directory before
mozc.data is compressed. The timing check covers warmed conversion CPU time.
"""
import argparse
import json
from pathlib import Path
from statistics import median
import subprocess
import tempfile

HERE = Path(__file__).resolve().parent

# stage1/README.md (0.1.98): 76/80/103 of 117 exact matches.
# Leave six cases of headroom for differences since that published measurement.
CASUAL_MINIMUM = (70, 74, 97)

# CPU time per kana for type + space, and per word for English/German.
# These intentionally generous ceilings catch large slowdowns across host CPUs.
CPU_BUDGET_MS = {"ja": 15, "en": 8, "de": 8}


def casual_cases(path):
    rows = path.read_text(encoding="utf-8").splitlines()[1::2]
    cases = []
    for row in rows:
        reading, expected = row.split("\t")
        cases.append((reading, expected.split("|")))
    if len(cases) != 117:
        raise ValueError(f"{path}: expected 117 held-out cases, got {len(cases)}")
    return cases


def casual_scores(cases, predictions, conversions):
    exact = top_three = converted = 0
    for (reading, expected), prediction, conversion in zip(
        cases, predictions, conversions, strict=True
    ):
        candidates = prediction["cands"]
        exact += (candidates or [reading])[0] in expected
        top_three += any(word in expected for word in candidates[:3])
        converted += "".join(part[1] for part in conversion["preedit"]) in expected
    return exact, top_three, converted


def prepare(cases):
    commands = ["ja\tlevel\t10"]
    predictions, conversions = [], []
    for reading, _ in cases:
        commands.extend(("ja\tnew", "ja\tfix\t1", "ja\tcontext\t"))
        predictions.append(len(commands))
        commands.extend((f"ja\ttype\t{reading}", "ja\tcancel", "ja\tnew"))
        commands.append(f"ja\ttype\t{reading}")
        conversions.append(len(commands))
        commands.extend(("ja\tspace", "ja\tcancel"))

    checks = [
        ("en\tword\t\tteh", "the"),
        ("en\tword\thi \ttomorrow", "tomorrow"),
        ("de\tword\tich gehe nach \thause", "Hause"),
    ]
    word_indices = list(range(len(commands), len(commands) + len(checks)))
    commands.extend(command for command, _ in checks)

    # Warm the same fixed workload once, then measure three rounds.
    english_words = [
        ("i am ", "plann"), ("we can ", "finsih"), ("do you ", "remeber"),
        ("i will see you ", "tomor"), ("", "implanning"), ("i think ", "teh"),
    ]
    german_words = [
        ("ich gehe nach ", "hause"), ("ich habe ", "geseh"), ("das ist ", "wikrlich"),
        ("wir bedanken uns ", "fur"), ("ich habe die ", "moglich"), ("ich esse ", "brot"),
    ]
    workloads = {
        "ja": [(f"ja\ttype\t{reading}", len(reading)) for reading, _ in cases[::8]],
        "en": [(f"en\tword\t{context}\t{word}", 1) for context, word in english_words],
        "de": [(f"de\tword\t{context}\t{word}", 1) for context, word in german_words],
    }
    samples = {language: [] for language in workloads}
    for run in range(4):
        for language, workload in workloads.items():
            measured = []
            for command, units in workload * (1 if language == "ja" else 20):
                if language == "ja":
                    commands.extend(("ja\tnew", "ja\tfix\t1", "ja\tcontext\t"))
                measured.append((len(commands), units))
                commands.append(command)
                if language == "ja":
                    measured.append((len(commands), 0))
                    commands.extend(("ja\tspace", "ja\tcancel"))
            if run:
                samples[language].append(measured)
    return commands, predictions, conversions, list(zip(word_indices, checks)), samples


def assess(cases, results, predictions, conversions, word_checks, samples):
    cpu, outputs = zip(*results)
    scores = casual_scores(cases, [outputs[i] for i in predictions], [outputs[i] for i in conversions])
    failures = []
    for label, obtained, minimum in zip(
        ("first candidate", "top three", "conversion key"), scores, CASUAL_MINIMUM, strict=True
    ):
        print(f"Japanese {label}: {obtained}/{len(cases)} (minimum {minimum})")
        if obtained < minimum:
            failures.append(f"Japanese {label}: {obtained} < {minimum}")

    for index, (command, expected) in word_checks:
        literal = command.split("\t")[-1]
        actual = outputs[index]["auto"] or literal
        # Sentence capitalization is handled by the keyboard. German noun case is native.
        if command.startswith("en"):
            actual = actual.lower()
        print(f"{command[:2]} {literal}: {actual} (expected {expected})")
        if actual != expected:
            failures.append(f"{literal}: expected {expected}, got {actual}")

    for language, rounds in samples.items():
        means = [sum(cpu[i] for i, _ in sample) / sum(n for _, n in sample) / 1e6 for sample in rounds]
        elapsed = median(means)
        maximum = CPU_BUDGET_MS[language]
        print(f"{language} CPU: {elapsed:.2f} ms per input unit (maximum {maximum})")
        if elapsed <= 0 or elapsed > maximum:
            failures.append(f"{language} CPU: {elapsed:.2f} ms outside (0, {maximum}]")
    return failures


def parse_output(output, commands):
    lines = output.removesuffix("\n").split("\n") if output else []
    if len(lines) != len(commands):
        raise ValueError(f"Native probe returned {len(lines)} of {len(commands)} responses")
    results = []
    for line, command in zip(lines, commands, strict=True):
        duration, answer = line.split("\t", 1)
        result = json.loads(answer)
        if "error" in result:
            raise ValueError(f"{command!r}: {result}")
        results.append((int(duration), result))
    return results


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("native_library", type=Path)
    parser.add_argument("assets", type=Path)
    args = parser.parse_args()
    cases = casual_cases(HERE / "casual.tsv")
    commands, predictions, conversions, checks, samples = prepare(cases)
    with tempfile.TemporaryDirectory(prefix="fude-conversion-") as directory:
        workspace = Path(directory)
        profile = workspace / "profile"
        profile.mkdir()
        probe = subprocess.run(
            ["java", HERE / "ConversionProbe.java",
             args.native_library, args.assets, profile],
            input="\n".join(commands) + "\n",
            stdout=subprocess.PIPE,
            encoding="utf-8",
            timeout=180,
            check=True,
        )
    failures = assess(cases, parse_output(probe.stdout, commands), predictions, conversions, checks, samples)
    if failures:
        raise SystemExit("Conversion regression:\n" + "\n".join(failures))


if __name__ == "__main__":
    main()
