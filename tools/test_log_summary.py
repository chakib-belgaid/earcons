"""Tests for log_summary.py on a synthetic log (python3 -m unittest discover -s tools)."""

from __future__ import annotations

import csv
import io
import tempfile
import unittest
from contextlib import redirect_stdout
from pathlib import Path

import log_summary

HEADER = "time_ms,event,id,package,channel,category,decision,screen_on,reason"
MIN = 60_000

LOG = "\n".join(
    [
        HEADER,
        # a: tapped after 2 minutes
        f"{0 * MIN},post,a,com.whatsapp,chat 1,messages,play,1,",
        f"{2 * MIN},remove,a,com.whatsapp,chat 1,,,,click",
        # b: sounded twice before being opened in the app; channel name with a comma and a quote
        f'{10 * MIN},post,b,com.whatsapp,"Family, ""home""",messages,play,0,',
        f'{12 * MIN},post,b,com.whatsapp,"Family, ""home""",messages,play,0,',
        f'{40 * MIN},remove,b,com.whatsapp,"Family, ""home""",,,,app_cancel',
        # c: tapped after 20 minutes
        f"{50 * MIN},post,c,com.whatsapp,chat 1,messages,dnd,0,",
        f"{70 * MIN},remove,c,com.whatsapp,chat 1,,,,click",
        # d: swiped, e: snoozed, f: still open
        f"{1 * MIN},post,d,com.google.android.gm,inbox,work,play,1,",
        f"{3 * MIN},remove,d,com.google.android.gm,inbox,,,,cancel",
        f"{4 * MIN},post,e,com.google.android.gm,inbox,work,play,1,",
        f"{5 * MIN},remove,e,com.google.android.gm,inbox,,,,snoozed",
        f"{6 * MIN},post,f,com.google.android.gm,inbox,work,ringer-vibrate,1,",
        # a removal with no recorded post is ignored
        f"{7 * MIN},remove,zz,com.android.systemui,battery,,,,cancel",
        # a reason the summary does not know
        f"{8 * MIN},post,g,com.example,x,other,play,0,",
        f"{9 * MIN},remove,g,com.example,x,,,,timeout",
    ]
)


def rows() -> list[dict[str, str]]:
    return list(csv.DictReader(io.StringIO(LOG)))


class JoinTest(unittest.TestCase):
    def test_outcomes(self) -> None:
        got = [(n.package, n.outcome) for n in log_summary.join(rows())]
        self.assertEqual(
            sorted(got),
            sorted(
                [
                    ("com.whatsapp", "tap"),
                    ("com.whatsapp", "replaced"),
                    ("com.whatsapp", "in-app"),
                    ("com.whatsapp", "tap"),
                    ("com.google.android.gm", "swipe"),
                    ("com.google.android.gm", "snooze"),
                    ("com.google.android.gm", "open"),
                    ("com.example", "other"),
                ]
            ),
        )

    def test_quoted_channel_and_delays(self) -> None:
        by_time = {n.posted_ms: n for n in log_summary.join(rows())}
        self.assertEqual(by_time[10 * MIN].channel, 'Family, "home"')
        self.assertEqual(by_time[10 * MIN].delay_ms, 2 * MIN)  # replaced by the second post
        self.assertEqual(by_time[12 * MIN].delay_ms, 28 * MIN)
        self.assertIsNone(by_time[6 * MIN].delay_ms)
        self.assertFalse(by_time[50 * MIN].screen_on)


class SummaryTest(unittest.TestCase):
    def test_per_app(self) -> None:
        table = {r["group"]: r for r in log_summary.summarise(log_summary.join(rows()))}
        whatsapp = table["com.whatsapp"]
        self.assertEqual(whatsapp["n"], 4)
        self.assertEqual((whatsapp["tap"], whatsapp["in-app"], whatsapp["replaced"]), (50, 25, 25))
        self.assertEqual(whatsapp["tap<5m"], 25)  # only the 2-minute tap
        self.assertEqual(whatsapp["median tap"], "11m")  # median of 2 and 20 minutes
        self.assertEqual(whatsapp["screen on"], 25)
        gmail = table["com.google.android.gm"]
        self.assertEqual((gmail["swipe"], gmail["snooze"], gmail["open"], gmail["median tap"]), (33, 33, 33, "-"))
        self.assertEqual(list(table)[0], "com.whatsapp")  # most notifications first

    def test_per_channel_and_min(self) -> None:
        table = log_summary.summarise(log_summary.join(rows()), by="channel", min_count=2)
        self.assertEqual(
            [r["group"] for r in table],
            ["com.google.android.gm / inbox", 'com.whatsapp / Family, "home"', "com.whatsapp / chat 1"],
        )

    def test_main_prints_table(self) -> None:
        with tempfile.TemporaryDirectory() as d:
            path = Path(d) / "events.csv"
            path.write_text(LOG + "\n", encoding="utf-8")
            out = io.StringIO()
            with redirect_stdout(out):
                self.assertEqual(log_summary.main([str(path)]), 0)
        text = out.getvalue()
        self.assertIn("8 notifications", text)
        self.assertIn("com.whatsapp", text)
        self.assertIn("median tap", text)

    def test_missing_file(self) -> None:
        self.assertEqual(log_summary.main(["/nonexistent/events.csv"]), 1)


if __name__ == "__main__":
    unittest.main()
