#!/usr/bin/env python3
"""Summarise the Earcons learning log: how each app's notifications get dealt with.

    ./device.sh pull-log                              # phone -> local/events.csv
    python3 tools/log_summary.py                      # one row per app
    python3 tools/log_summary.py --by channel         # one row per app and channel
    python3 tools/log_summary.py path/to/events.csv --min 5

Each "post" line (a notification that would make a sound) is joined with the next "remove" line that
has the same id. Outcomes: tap (opened from the shade), in-app (the app removed it, often because
you opened the app another way), swipe, clear (clear all), snooze, replaced (the same notification
sounded again before you acted), open (still in the shade when the log was pulled), other.
"""

from __future__ import annotations

import argparse
import csv
import statistics
import sys
from collections import defaultdict
from collections.abc import Iterable
from dataclasses import dataclass
from datetime import datetime
from pathlib import Path

OUTCOMES = {
    "click": "tap",
    "app_cancel": "in-app",
    "app_cancel_all": "in-app",
    "cancel": "swipe",
    "cancel_all": "clear",
    "snoozed": "snooze",
}
COLUMNS = ["tap", "in-app", "swipe", "clear", "snooze", "replaced", "open", "other"]
QUICK_MS = 5 * 60 * 1000


@dataclass
class Notification:
    package: str
    channel: str
    category: str
    decision: str
    screen_on: bool
    posted_ms: int
    outcome: str = "open"
    ended_ms: int | None = None

    @property
    def delay_ms(self) -> int | None:
        return None if self.ended_ms is None else self.ended_ms - self.posted_ms


def join(rows: Iterable[dict[str, str]]) -> list[Notification]:
    """Pairs each post with its removal. Removals with no recorded post (silent notifications,
    or ones posted before logging started) are dropped."""
    notifications: list[Notification] = []
    pending: dict[str, Notification] = {}
    for row in sorted(rows, key=lambda r: int(r["time_ms"])):
        time_ms, nid = int(row["time_ms"]), row["id"]
        if row["event"] == "post":
            earlier = pending.get(nid)
            if earlier is not None:
                earlier.outcome, earlier.ended_ms = "replaced", time_ms
            n = Notification(
                package=row["package"],
                channel=row["channel"],
                category=row["category"],
                decision=row["decision"],
                screen_on=row["screen_on"] == "1",
                posted_ms=time_ms,
            )
            notifications.append(n)
            pending[nid] = n
        elif row["event"] == "remove":
            n = pending.pop(nid, None)
            if n is not None:
                n.outcome, n.ended_ms = OUTCOMES.get(row["reason"], "other"), time_ms
    return notifications


def summarise(notifications: list[Notification], by: str = "app", min_count: int = 1) -> list[dict[str, object]]:
    groups: dict[tuple[str, ...], list[Notification]] = defaultdict(list)
    for n in notifications:
        key = (n.package,) if by == "app" else (n.package, n.channel)
        groups[key].append(n)
    table = []
    for key, items in groups.items():
        if len(items) < min_count:
            continue
        count = len(items)
        row: dict[str, object] = {"group": " / ".join(key), "n": count}
        for column in COLUMNS:
            row[column] = round(100 * sum(n.outcome == column for n in items) / count)
        taps = [n.delay_ms for n in items if n.outcome == "tap" and n.delay_ms is not None]
        row["tap<5m"] = round(100 * sum(d <= QUICK_MS for d in taps) / count)
        row["median tap"] = _duration(statistics.median(taps)) if taps else "-"
        row["screen on"] = round(100 * sum(n.screen_on for n in items) / count)
        table.append(row)
    table.sort(key=lambda r: (-int(r["n"]), str(r["group"])))  # type: ignore[call-overload]
    return table


def _duration(ms: float) -> str:
    seconds = ms / 1000
    if seconds < 60:
        return f"{seconds:.0f}s"
    if seconds < 3600:
        return f"{seconds / 60:.0f}m"
    return f"{seconds / 3600:.1f}h"


def render(table: list[dict[str, object]]) -> str:
    if not table:
        return "no notifications to summarise"
    headers = ["group", "n", *COLUMNS, "tap<5m", "median tap", "screen on"]
    cells = [
        [str(r[h]) + ("%" if h in COLUMNS or h in ("tap<5m", "screen on") else "") for h in headers] for r in table
    ]
    widths = [max(len(h), *(len(c[i]) for c in cells)) for i, h in enumerate(headers)]
    lines = [
        "  ".join(h.ljust(w) if i == 0 else h.rjust(w) for i, (h, w) in enumerate(zip(headers, widths, strict=True)))
    ]
    for c in cells:
        lines.append(
            "  ".join(v.ljust(w) if i == 0 else v.rjust(w) for i, (v, w) in enumerate(zip(c, widths, strict=True)))
        )
    return "\n".join(lines)


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("csv", nargs="?", default="local/events.csv", type=Path)
    parser.add_argument("--by", choices=["app", "channel"], default="app")
    parser.add_argument("--min", type=int, default=1, help="hide groups with fewer notifications")
    args = parser.parse_args(argv)
    if not args.csv.exists():
        print(f"{args.csv} not found: run ./device.sh pull-log first", file=sys.stderr)
        return 1
    with args.csv.open(newline="", encoding="utf-8") as f:
        notifications = join(csv.DictReader(f))
    if notifications:
        first = datetime.fromtimestamp(min(n.posted_ms for n in notifications) / 1000)
        last = datetime.fromtimestamp(max(n.posted_ms for n in notifications) / 1000)
        print(f"{len(notifications)} notifications, {first:%Y-%m-%d %H:%M} to {last:%Y-%m-%d %H:%M}\n")
    print(render(summarise(notifications, args.by, args.min)))
    return 0


if __name__ == "__main__":
    sys.exit(main())
