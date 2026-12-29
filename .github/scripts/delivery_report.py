"""Offline Rodi report. Reads one local JSON snapshot. Never triggers a workflow."""
import argparse
from collections import Counter
from datetime import datetime, timezone
import json
from pathlib import Path
import sys


def require(ok, reason):
    if not ok:
        raise ValueError(reason)


def utc(value):
    t = datetime.fromisoformat(value.replace("Z", "+00:00"))
    require(t.tzinfo is not None, "missing timezone")
    return t.astimezone(timezone.utc)


def ci(runs):
    require(isinstance(runs, list) and runs, "no runs")
    seen = set()
    results = []
    for run in runs:
        key = run["repo"], run["run_id"]
        require(key not in seen, "duplicate run")
        seen.add(key)
        attempts = sorted(run["attempts"], key=lambda a: a["run_attempt"])
        require(attempts and len({a["head_sha"] for a in attempts}) == 1, "unknown revision")
        raw = counted = failures = seconds = raw_seconds = 0
        history = Counter()
        last = None
        for index, attempt in enumerate(attempts, 1):
            start = utc(attempt["run_started_at"])
            require(attempt["run_attempt"] == index and (last is None or start > last),
                    "missing, repeated or unordered attempt")
            last = start
            jobs = attempt["jobs"]
            require(jobs and len(jobs) == attempt["total_count"], "incomplete job page")
            require(len({j["id"] for j in jobs}) == len(jobs), "duplicate job id in attempt")
            carried = Counter()
            for job in jobs:
                begin, end = utc(job["started_at"]), utc(job["completed_at"])
                require(begin <= end and job["conclusion"] and job["steps"], "unfinished job")
                duration = (end - begin).total_seconds()
                raw += 1
                raw_seconds += duration
                # GitHub can assign a new ID to an earlier attempt's successful job.
                # Do not collapse simultaneous matrix jobs or genuine later re-runs.
                identity = (job["name"], begin, end, job["conclusion"],
                            tuple(tuple(step) for step in job["steps"]))
                if begin < start:
                    carried[identity] += 1
                    require(end <= start and carried[identity] <= history[identity],
                            "unmatched earlier job, check attempts or timestamps")
                    continue
                history[identity] += 1
                counted += 1
                failures += job["conclusion"] == "failure"
                seconds += duration
        results.append(dict(repo=key[0], run_id=key[1], attempts=len(attempts),
                            rows=raw, executed=counted, carried=raw-counted,
                            failed_jobs=failures, raw_seconds=raw_seconds,
                            job_seconds=seconds, last_conclusion=attempts[-1]["conclusion"]))
    totals = {k: sum(row[k] for row in results) for k in
              ("rows", "executed", "carried", "failed_jobs", "raw_seconds", "job_seconds")}
    return {"runs": results, "totals": totals, "billing": "UNKNOWN"}


def play(data):
    target = data["target"]
    code = target["versionCode"]
    require(type(code) is int and code > 0 and target["package"] == "com.dororong.rodi"
            and target["track"] == "production", "invalid Rodi target")
    summary, snapshot = data.get("summary"), data.get("trackSnapshot")
    if not summary:
        return "UNKNOWN"
    if any(summary.get(k) != target[k] for k in ("package", "track")):
        return "UNKNOWN"
    if summary.get("releaseLifecycleState") != "RELEASE_LIFECYCLE_STATE_PUBLISHED":
        return "UNKNOWN"
    if not any(type(a.get("versionCode")) is int and a["versionCode"] == code
               for a in summary["activeArtifacts"]):
        return "UNKNOWN"
    if not snapshot:
        return "PUBLISHED_SCOPE_UNKNOWN"
    # Only describe one confirmed, committed snapshot, never an open Play edit.
    if (snapshot.get("committed") is not True or not data.get("asOf")
            or any(snapshot.get(k) != target[k] for k in ("package", "track"))
            or any(utc(src["observedAt"]) != utc(data["asOf"]) for src in (summary, snapshot))):
        return "UNKNOWN"
    matches = []
    for release in snapshot["releases"]:
        codes = release["versionCodes"]
        require(isinstance(codes, list) and codes and
                all(isinstance(c, str) and c.isascii() and c.isdecimal()
                    and str(int(c)) == c and int(c) > 0 for c in codes), "invalid versionCodes")
        if str(code) in codes:
            matches.append(release)
    if len(matches) != 1:
        return "UNKNOWN"
    match = matches[0]
    status, fraction = match.get("status"), match.get("userFraction")
    if status == "halted":
        return "HALTED"
    if status == "inProgress" and type(fraction) in (float, int) and 0 < fraction < 1:
        return "PARTIAL"
    if status == "completed" and fraction is None and "countryTargeting" not in match:
        return "TRACK_COMPLETED"
    return "UNKNOWN"


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("mode", choices=("ci", "play"))
    parser.add_argument("snapshot", type=Path)
    args = parser.parse_args()
    try:
        data = json.loads(args.snapshot.read_text(encoding="utf-8"))
        if args.mode == "ci":
            print(json.dumps(ci(data), ensure_ascii=False, indent=2))
            return 0
        state = play(data)
        print(json.dumps({"target": data["target"], "asOf": data.get("asOf"), "state": state}))
        return 0 if state == "TRACK_COMPLETED" else 3
    except (OSError, ValueError, TypeError, AttributeError, KeyError, OverflowError) as exc:
        print(json.dumps({"state": "UNKNOWN", "error": type(exc).__name__}), file=sys.stderr)
        return 2


if __name__ == "__main__":
    sys.exit(main())
