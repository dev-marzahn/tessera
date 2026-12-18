#!/usr/bin/env python3
from dataclasses import dataclass
from pathlib import Path
import sys
import xml.etree.ElementTree as ET


@dataclass(frozen=True, order=True)
class Failure:
    classname: str
    name: str
    message: str


@dataclass(frozen=True)
class Results:
    total: int
    skipped: int
    suites: int
    failures: list[Failure]
    parse_errors: list[str]


def is_junit_report(path: Path) -> bool:
    parts = path.parts
    for index in range(len(parts) - 2):
        if parts[index] == "build" and parts[index + 1] == "test-results":
            return True
        if (
            parts[index] == "build"
            and parts[index + 1] == "outputs"
            and parts[index + 2] == "androidTest-results"
        ):
            return True
    return False


def first_line(text: str) -> str:
    for line in text.splitlines():
        stripped = line.strip()
        if stripped:
            return stripped[:200]
    return ""


def collect_results(root: Path) -> Results:
    total = 0
    skipped = 0
    suites = 0
    failures: list[Failure] = []
    parse_errors: list[str] = []

    for xml_path in sorted(root.rglob("*.xml")):
        if not is_junit_report(xml_path):
            continue
        try:
            tree = ET.parse(xml_path)
        except ET.ParseError as exc:
            parse_errors.append(f"{xml_path}: {exc}")
            continue

        xml_root = tree.getroot()
        if xml_root.tag == "testsuite":
            suite_nodes = [xml_root]
        elif xml_root.tag == "testsuites":
            suite_nodes = list(xml_root.findall("testsuite"))
        else:
            continue

        for suite in suite_nodes:
            suites += 1
            for testcase in suite.findall("testcase"):
                total += 1
                failure_node = testcase.find("failure")
                if failure_node is None:
                    failure_node = testcase.find("error")
                if failure_node is not None:
                    classname = testcase.attrib.get("classname", "")
                    name = testcase.attrib.get("name", "")
                    raw_message = failure_node.attrib.get("message") or failure_node.text or ""
                    failures.append(Failure(classname, name, first_line(raw_message)))
                elif testcase.find("skipped") is not None:
                    skipped += 1

    failures.sort()
    return Results(total=total, skipped=skipped, suites=suites, failures=failures, parse_errors=parse_errors)


def format_summary(commit: str, outcome: str, results: Results) -> str:
    short_sha = commit[:7]
    failed = outcome != "success" or bool(results.failures) or bool(results.parse_errors)
    passed_count = results.total - results.skipped - len(results.failures)

    if failed:
        status = "FAILED"
    elif passed_count == 0:
        status = "WARNING"
    else:
        status = "PASSED"

    lines = [f"## Nightly heavyTest — {status} (`{short_sha}`)", ""]

    if failed:
        if results.failures:
            skipped_note = f" ({results.skipped} skipped)" if results.skipped else ""
            lines.append(f"{len(results.failures)} failing test(s) out of {results.total}{skipped_note}:")
            lines.append("")
            for failure in results.failures:
                label = f"{failure.classname}.{failure.name}" if failure.classname else failure.name
                if failure.message:
                    lines.append(f"- `{label}` — {failure.message}")
                else:
                    lines.append(f"- `{label}`")
        else:
            lines.append(
                f"`heavyTest` finished with outcome `{outcome}` and no failing JUnit test cases were recorded. Check the job log for build, setup, or emulator errors."
            )

        if results.parse_errors:
            lines.append("")
            lines.append("Unreadable JUnit reports:")
            for err in results.parse_errors:
                lines.append(f"- `{err}`")
    elif results.total == 0:
        lines.append(
            "Warning: `heavyTest` succeeded, but no JUnit test cases were found. Check the job log and report paths."
        )
    elif passed_count == 0:
        suite_word = "suite" if results.suites == 1 else "suites"
        lines.append(
            f"Warning: 0 tests passed ({results.skipped} skipped) across {results.suites} test {suite_word}."
        )
    else:
        test_word = "test" if passed_count == 1 else "tests"
        suite_word = "suite" if results.suites == 1 else "suites"
        if results.skipped:
            lines.append(
                f"{passed_count} {test_word} passed, {results.skipped} skipped across {results.suites} test {suite_word}."
            )
        else:
            lines.append(f"All {passed_count} {test_word} passed across {results.suites} test {suite_word}.")

    return "\n".join(lines) + "\n"


def main(argv: list[str]) -> int:
    if len(argv) != 4:
        sys.stderr.write("nightly-summary: usage: nightly-summary.py <search-root> <commit> <outcome>\n")
        return 1
    search_root = Path(argv[1])
    commit = argv[2]
    outcome = argv[3]
    results = collect_results(search_root)
    sys.stdout.write(format_summary(commit, outcome, results))
    return 0


if __name__ == "__main__":
    raise SystemExit(main(sys.argv))
