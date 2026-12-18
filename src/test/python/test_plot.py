import tempfile
import unittest
from pathlib import Path
from src.main.python.analytical import curves, tails
from src.main.python.plot import read


class PlotTest(unittest.TestCase):
    def test_analytical(self):
        self.assertEqual(7, len(list(curves())))
        self.assertEqual(tails(0.5, 2, 2), [0.5625, 0.0625])
        for _, _, _, x, series in curves():
            for y in series.values():
                self.assertEqual(len(x), len(y))
                self.assertTrue(all(0 <= v <= 3 for v in y))

    def test_txt_input(self):
        with tempfile.TemporaryDirectory() as folder:
            root = Path(folder)
            logs = root / "dist"
            logs.mkdir()
            text = "0⟷2\n [0, 1, 2], 3 2\n-----------\n50\n"
            (logs / "50#1-0.9-3-0.6-6-1-Online.txt").write_text(text)
            (logs / "test-Online.txt").write_text(text)
            (root / "trial.csv").write_text("ignore")
            rows = read(root)
            self.assertEqual(rows["throughput"].tolist(), [2])
            self.assertEqual(rows["algorithm"].tolist(), ["Online"])

    def test_plot_handoff(self):
        import json
        from src.main.python.plot import publish, document, analytical_children

        with tempfile.TemporaryDirectory() as folder:
            file = Path(folder) / "plot/last-plot-data.json"
            publish(file, document(analytical_children(), True))
            children = json.loads(file.read_text())["children"]
            self.assertEqual(len(children), 7)
            self.assertEqual(children[0]["solutionList"], ["Separate", "Parallel"])

    def test_journal_boundaries_and_duplicate_pairs(self):
        from src.main.python.records import parse
        from io import StringIO

        text = (
            "0⟷2\n [0, 1, 2], 3 2 // online\n"
            "  [0, 4, 2], 3 1 1\n [0, 2], 2 1 // offline\n"
            " [0, 1, 2], 4 // recovery\n-----------\n50\n0.02307128906480713\n0.9\n3\n"
        )
        first, footer = parse(StringIO(text))
        self.assertFalse(first["footer"])
        self.assertEqual(
            (first["throughput"], first["paths"], first["successes"]), (3, 2, 1)
        )
        self.assertEqual(first["channels"], 18)
        self.assertEqual(first["per_major"], [3, 0])
        self.assertEqual(first["allocated"], [5])
        self.assertTrue(footer["footer"])
        self.assertEqual(footer["throughput"], 0)

    def test_recovery_groups(self):
        import json
        import pandas as pd
        from src.main.python.plot import paper_curves

        config = json.loads(Path("src/main/resources/config/paper.json").read_text())
        row = dict(
            nodes=100,
            degree=6,
            p=0.6,
            q=0.9,
            k=3,
            pairs=10,
            algorithm="Online",
            throughput=4,
            paths=2,
            successes=1,
            channels=12,
            lengths=[3],
            widths=[2],
            per_major=[2, 0],
            allocated=[4],
        )
        groups = {
            name: lines
            for name, _, _, lines in paper_curves(pd.DataFrame([row]), config)
        }
        self.assertEqual(len(groups), 38)
        self.assertEqual(
            groups["a2-rp-succ-pairs-6-100-06-09-3-nsd"]["Online"][1][-1], 2
        )
        self.assertEqual(groups["succ-pairs-6-100-06-09-3-nsd"]["Online"][1][-1], 1)

    def test_original_record_details(self):
        from src.main.python.records import parse_log

        with tempfile.TemporaryDirectory() as folder:
            path = Path(folder) / "record.txt"
            path.write_text(
                "0⟷2, 0⟷2\n [0, 1, 2], 4 // recovery\n [0, 2], 2 1 // offline\n  [0, 1, 2], 2 1 1\n-----------\n50\n"
            )
            (row,) = parse_log(path)
            self.assertEqual(row["ops"], [(0, 2), (0, 2)])
            self.assertEqual((row["rpCnt"], row["rpChannelCnt"]), (1, 4))
            (major,) = row["majorPaths"]
            self.assertEqual(major["type"], "Offline")
            self.assertEqual(
                major["recoveryPaths"], [dict(path=[0, 1, 2], width=2, good=1, taken=1)]
            )

    def test_legacy_plot_file(self):
        from src.main.python.plot import load_document

        with tempfile.TemporaryDirectory() as folder:
            path = Path(folder) / "last-plot-data.json"
            path.write_text(
                "{'children': [{'solutionList': ('Separate', 'Parallel'),}],}"
            )
            self.assertEqual(
                load_document(path)["children"][0]["solutionList"],
                ("Separate", "Parallel"),
            )

    def test_round_filter(self):
        with tempfile.TemporaryDirectory() as folder:
            root = Path(folder)
            logs = root / "dist"
            logs.mkdir()
            for idx in (1, 2):
                (logs / f"50#{idx}-0.9-3-0.6-6-1-Online.txt").write_text(
                    "0⟷2\n [0, 2], 1 1\n50\n"
                )
            (logs / "other#trace.txt").write_text("ignore")
            self.assertEqual(read(root, 1)["round"].tolist(), [1])

    def test_managed_watcher_acknowledges_only_completed_new_document(self):
        import hashlib
        from unittest.mock import patch
        from src.main.python import plot

        with tempfile.TemporaryDirectory() as folder:
            sync = Path(folder)
            data = sync / "last-plot-data.json"
            plot.publish(data, {"children": ["old"]})
            fresh = {"children": ["new"]}
            seen = []

            def render(doc, output):
                self.assertEqual(doc, fresh)
                self.assertFalse(marker().exists())
                seen.append(doc)

            def marker():
                return sync / hashlib.sha256(data.read_bytes()).hexdigest()

            def poll(_):
                self.assertTrue((sync / "ready").exists())
                if seen:
                    self.assertTrue(marker().exists())
                    raise StopIteration
                plot.publish(data, fresh)

            with patch.object(plot, "render", render), patch.object(
                plot.time, "sleep", poll
            ):
                with self.assertRaises(StopIteration):
                    plot.watch(data, sync / "dist", sync)
            self.assertEqual(seen, [fresh])

    def test_launcher_closes_own_watcher_on_error(self):
        from unittest.mock import patch
        import run

        with patch.object(run.subprocess, "Popen") as start, patch.object(
            run, "wait_for"
        ):
            process = start.return_value
            process.poll.return_value = None
            with self.assertRaises(KeyboardInterrupt):
                with run.plot_watcher(Path("python"), Path("dist")) as (_, sync):
                    raise KeyboardInterrupt
            process.terminate.assert_called_once()
            process.wait.assert_called_once()
            self.assertFalse(sync.exists())
