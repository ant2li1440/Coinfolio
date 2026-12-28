"""Fails when CodeQL's reports hold a finding of high severity: python3 codeql-gate.py <directory of .sarif files>.

Each finding is printed, the high ones as errors of the run. CodeQL itself only lists them in the Security tab.
"""
import json
import pathlib
import sys

HIGH = 7.0  # GitHub's own border of «high»: https://docs.github.com/code-security/code-scanning


def findings(report):
    for run in report["runs"]:
        tools = [run["tool"]["driver"], *run["tool"].get("extensions", [])]
        rules = {rule["id"]: rule for tool in tools for rule in tool.get("rules", [])}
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


def main(directory):
    reports = sorted(pathlib.Path(directory).glob("**/*.sarif"))
    if not reports:
        sys.exit(f"No report in {directory}")
    found = sorted({one for path in reports for one in findings(json.loads(path.read_text()))}, reverse=True)
    for severity, rule, file, line, text in found:
        kind = "error" if severity >= HIGH else "warning"
        print(f"::{kind} file={file},line={line}::{rule} ({severity}): {text}")
    high = sum(one[0] >= HIGH for one in found)
    print(f"{len(reports)} reports, {len(found)} findings, {high} high")
    return 1 if high else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1]))
