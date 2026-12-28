"""Fails when CodeQL's reports hold a finding of high severity: python3 codeql-gate.py <directory of .sarif files>.

Each finding is printed, the high ones as errors of the run. CodeQL itself only lists them in the Security tab.

A high finding looked at and found harmless is named in .github/codeql-exceptions.json by its rule, its file and the
very line of code, with the reason and the day until which that holds. An exception that is out of date, or that no
finding needs any more, fails as well, so the list does not outlive what it was written for.
"""
import datetime
import json
import pathlib
import sys

HIGH = 7.0  # GitHub's own border of «high»: https://docs.github.com/code-security/code-scanning
EXCEPTIONS = pathlib.Path(".github/codeql-exceptions.json")


def findings(report):
    for run in report["runs"]:
        rules = rules_of(run)
        for result in run.get("results", []):
            rule = rules.get(result["ruleId"], {})
            severity = float(rule.get("properties", {}).get("security-severity", 0))
            place = result["locations"][0]["physicalLocation"]
            yield (
                severity,
                result["ruleId"],
                place["artifactLocation"]["uri"],
                place.get("region", {}).get("startLine", 1),
                result["message"]["text"].splitlines()[0],
            )


def rules_of(run):
    tools = [run["tool"]["driver"], *run["tool"].get("extensions", [])]
    return {rule["id"]: rule for tool in tools for rule in tool.get("rules", [])}


def code(file, line):
    lines = pathlib.Path(file).read_text(encoding="utf-8").splitlines()
    return lines[line - 1].strip() if line <= len(lines) else ""


def exceptions(today):
    """The exceptions as {(rule, file, line of code): reason}, and what is wrong with the list itself."""
    allowed, wrong = {}, []
    for one in json.loads(EXCEPTIONS.read_text(encoding="utf-8")):
        if datetime.date.fromisoformat(one["until"]) < today:
            wrong.append(f"The exception for {one['rule']} in {one['file']} held until {one['until']}: look again")
            continue
        allowed.update({(one["rule"], one["file"], line): one["reason"] for line in one["lines"]})
    return allowed, wrong


def main(directory):
    paths = sorted(pathlib.Path(directory).glob("**/*.sarif"))
    if not paths:
        sys.exit(f"No report in {directory}")
    reports = [json.loads(path.read_text(encoding="utf-8")) for path in paths]
    allowed, wrong = exceptions(datetime.date.today())
    asked = {rule for report in reports for run in report["runs"] for rule in rules_of(run)}
    needed, high = set(), 0
    found = sorted({one for report in reports for one in findings(report)}, reverse=True)
    for severity, rule, file, line, text in found:
        place = (rule, file, code(file, line)) if severity >= HIGH else None
        if place in allowed:
            needed.add(place)
            print(f"::notice file={file},line={line}::{rule} ({severity}), an exception: {allowed[place]}")
            continue
        high += severity >= HIGH
        kind = "error" if severity >= HIGH else "warning"
        print(f"::{kind} file={file},line={line}::{rule} ({severity}): {text}")
    # Only of the rules this run asked about: each language has a run of its own.
    wrong += [f"No finding needs the exception for {rule} in {file}: {line}"
              for rule, file, line in allowed.keys() - needed if rule in asked]
    for one in wrong:
        print(f"::error::{one}")
    print(f"{len(reports)} reports, {len(found)} findings, {high} high, {len(needed)} exceptions")
    return 1 if high or wrong else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1]))
