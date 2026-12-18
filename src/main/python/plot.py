"""Render complete or partial experimental data, and independent theoretical curves."""

import argparse
import hashlib
import ast
import json
import math
import time
from tempfile import NamedTemporaryFile
from pathlib import Path

import matplotlib

matplotlib.use("Agg")
import matplotlib.pyplot as plt
import pandas as pd
from .analytical import curves
from .records import records

AXES = dict(
    nodes="|V|",
    degree="Average node degree",
    p="Average channel success rate",
    q="Swapping success rate",
    k="Link state broadcast range k",
    pairs="# S-D pairs in one time slot",
)
METRICS = dict(
    throughput="Throughput (eps)",
    successes="# succ S-D pairs",
    paths="# succ main paths",
    channels="# occupied channels",
)
VECTORS = dict(
    lengths="Length of recovery path",
    widths="Width of recovery path",
    per_major="# recovery paths per major path",
    allocated="Total width of allocated major paths",
)
NAMES = {
    "Online": "Q-CAST",
    "Online-R": r"Q-CAST\R",
    "SL": "SLMP",
    "Greedy_H": "Greedy",
    "CR": "Q-PASS",
    "CR-R": r"Q-PASS\R",
}


def read(folder, rounds=None):
    return pd.DataFrame.from_records(records(folder, rounds))


def paper_curves(data, config):
    """Yield the original 38 experiment series, in Plot.main order."""
    from collections import Counter
    from math import nan

    baseline = {a: config[a][0] for a in AXES}
    groups = {key: rows for key, rows in data.groupby([*AXES, "algorithm"])}
    empty = data.iloc[:0]
    common = ("Online", "SL", "Greedy_H", "CR")
    compare = ("Online", "Online-R", "CR", "CR-R")
    tags = dict(nodes="n", degree="d", pairs="nsd", k="k", p="p", q="q")

    def rows(alg, **change):
        values = baseline | change
        return groups.get((*[values[a] for a in AXES], alg), empty)

    def suffix(axis=None, **change):
        values = baseline | change
        if axis:
            values[axis] = tags[axis]
        return "-".join(
            str(values[a]) for a in ("degree", "nodes", "p", "q", "k", "pairs")
        ).replace(".", "")

    def distributions(series, truncate=False):
        # The original grows the shared x grid after each series, then pads with ones.
        result = {}
        high = 0
        for label, values in series.items():
            counts = Counter(values)
            total = sum(counts.values())
            high = max(high, max(counts, default=0))
            cumul = 0
            line = []
            for i in range(high + 1):
                cumul += counts[i]
                line.append((cumul if i <= 1000 else 0) / total if total else nan)
            result[label] = line
        if truncate:
            high = max(
                next((i for i, v in enumerate(line) if v > 0.99), -1)
                for line in result.values()
            )
        x = list(range(high + 1))
        return {
            a: (x, (line + [1.0] * (len(x) - len(line)))[: len(x)])
            for a, line in result.items()
        }

    def averages(axis, names, metrics, prefix=""):
        values = sorted(config[axis])
        x = [0, 3, 6, 9] if axis == "k" and values == [0, 3, 6, 10000] else values
        for title, col in metrics:
            series = {
                alg: (x, [rows(alg, **{axis: v})[col].mean() for v in values])
                for alg in names
            }
            yield prefix + title + "-" + suffix(axis), AXES[axis], METRICS[col], series

    for change in ({}, {"p": 0.3}, {"nodes": 400}):
        series = {
            alg: rows(alg, **change).throughput
            for alg in (*common, "BotCap", "SumDist", "MultiMetric")
        }
        yield "throughput-cdf-" + suffix(**change), METRICS[
            "throughput"
        ], "CDF", distributions(series)
    for axis in ("degree", "k", "nodes", "pairs", "p", "q"):
        yield from averages(
            axis,
            common,
            [
                ("throughput", "throughput"),
                ("succ-paths", "paths"),
                ("succ-pairs", "successes"),
            ],
        )

    for tag, names in (("", common), ("-noA1", common[:3]), ("-rp", compare)):
        means = {a: rows(a).groupby("throughput").channels.mean() for a in names}
        x = list(
            range(1 + max([0] + [max(m.index, default=0) for m in means.values()]))
        )
        yield "channels-throughput-" + suffix() + tag, METRICS["throughput"], METRICS[
            "channels"
        ], {a: (x, m.reindex(x).tolist()) for a, m in means.items()}
    yield "mp-cdf-" + suffix(), VECTORS["allocated"], "CDF", distributions(
        {a: rows(a).allocated.explode().dropna() for a in common}
    )

    # Recovery figures use counts of successful paths even for the historical
    # filenames containing "succ-pairs". Only the ordinary pair plots deduplicate.
    metrics = [("throughput", "throughput"), ("succ-pairs", "paths")]
    yield from averages("pairs", compare[2:], metrics, "a1-rp-")
    for axis in ("pairs", "nodes"):
        for tag, col in (
            ("len", "lengths"),
            ("wid", "widths"),
            ("wid-per-mp", "per_major"),
        ):
            series = {}
            for value in sorted(config[axis]):
                label = (
                    f"|V| = {value}"
                    if axis == "nodes"
                    else f"{value} S-D pair" + ("s" if value > 1 else "")
                )
                series[label] = rows("Online", **{axis: value})[col].explode().dropna()
            yield "a2-rp-" + tag + "-cdf-" + suffix(axis), VECTORS[
                col
            ], "CDF", distributions(series, col == "widths")
        if axis == "pairs":
            yield "rp-throughput-cdf-" + suffix(), METRICS[
                "throughput"
            ], "CDF", distributions({a: rows(a).throughput for a in compare})
    for axis in ("nodes", "pairs"):
        yield from averages(axis, compare[:2], metrics, "a2-rp-")


def experiment_child(name, xlabel, ylabel, lines):
    x = list(next(iter(lines.values()))[0])
    # The original throughput CDF uses the raw CR label.
    labels = [
        a if a == "CR" and name.startswith("throughput-cdf-") else NAMES.get(a, a)
        for a in lines
    ]
    child = dict(
        name=name,
        solutionList=labels,
        xTitle=xlabel,
        yTitle=ylabel,
        x=x,
        y=[
            [float(v) if math.isfinite(v) else None for v in values]
            for _, values in lines.values()
        ],
    )
    if name.startswith("throughput-cdf-"):
        del child["yTitle"]
    if name.startswith("a1-rp-succ-pairs"):
        child["yTitle"] = METRICS["successes"]
    if name.startswith("a2-rp-succ-pairs"):
        child["yTitle"] = "Success S-D pairs"
    if ylabel == "CDF":
        child.update(markerSize=0, xLimit=[0, x[-1] if x else 0], yLimit=[0, 1])
        if name.startswith("a2-rp-") and name.endswith("-nsd"):
            child.update(
                legendColumn=2, legendFontSize=10, legendAutomaticallyReorder=False
            )
    if xlabel == METRICS["throughput"]:
        child["xTicks&Labels"] = x[::5]
    if xlabel == AXES["nodes"]:
        child["xLog"] = True
        child["xTicks&Labels"] = [x, list(map(str, x))]
    if xlabel == AXES["k"] and x == [0, 3, 6, 9]:
        child["xTicks&Labels"] = [x, ["0", "3", "6", "∞"]]
    return child


def document(children, theory=False):
    size = 24 if theory else 22
    doc = dict(
        type="line",
        figWidth=600,
        figHeight=350,
        usetex=False,
        legendLoc="best",
        legendColumn=1,
        markerSize=8,
        lineWidth=1,
        xLog=False,
        yLog=False,
        xGrid=theory,
        yGrid=theory,
        xFontSize=size,
        xTickRotate=False,
        yFontSize=size,
        legendFontSize=18 if theory else 14,
        output=True,
        show=False,
        children=list(children),
    )
    if theory:
        doc["mainColors"] = [
            "#0072bc",
            "#d85119",
            "#edb021",
            "#7a8cbf",
            "#009d70",
            "#979797",
            "#53b2ea",
        ]
    return doc


def analytical_children():
    for name, xlabel, ylabel, x, series in curves():
        yield dict(
            name=name,
            markerSize=8 if name.startswith("E-hops") else 0,
            figTitle="",
            xTitle=xlabel,
            yTitle=ylabel,
            solutionList=list(series),
            x=x,
            y=list(series.values()),
        )


def publish(path, doc):
    path.parent.mkdir(parents=True, exist_ok=True)
    text = json.dumps(doc, allow_nan=False, ensure_ascii=False, indent=2)
    with NamedTemporaryFile(
        mode="w", encoding="utf-8", dir=path.parent, delete=False
    ) as temp:
        temp.write(text)
    Path(temp.name).replace(path)


def render(doc, folder):
    folder.mkdir(parents=True, exist_ok=True)
    for item in doc["children"]:
        opts = doc | item
        name = item["name"]
        if not name or Path(name).name != name:
            raise ValueError("Invalid figure name")
        fig, ax = plt.subplots(
            figsize=(opts["figWidth"] / 72, opts["figHeight"] / 72),
            layout="constrained",
        )
        if "mainColors" in opts:
            ax.set_prop_cycle(color=opts["mainColors"])
        for i, (label, y) in enumerate(
            zip(item["solutionList"], item["y"], strict=True)
        ):
            ax.plot(
                item["x"][: len(y)],
                y,
                label=label,
                marker="os^DvP<>*h"[i % 10] if opts["markerSize"] else None,
                markersize=opts["markerSize"],
                linewidth=opts["lineWidth"],
            )
        for axis in ("x", "y"):
            if opts.get(axis + "Log"):
                getattr(ax, "set_" + axis + "scale")("log")
            ticks = opts.get(axis + "Ticks&Labels")
            if ticks:
                getattr(ax, "set_" + axis + "ticks")(
                    *(ticks if isinstance(ticks[0], list) else [ticks])
                )
            limits = opts.get(axis + "Limit")
            if limits and limits[0] < limits[1]:
                getattr(ax, "set_" + axis + "lim")(limits)
            title = opts.get(axis + "Title", "").replace(r"\#", "#")
            getattr(ax, "set_" + axis + "label")(
                title, fontsize=opts[axis + "FontSize"]
            )
            ax.grid(opts[axis + "Grid"], axis=axis)
        ax.legend(
            loc=opts["legendLoc"],
            ncols=opts["legendColumn"],
            fontsize=opts["legendFontSize"],
        )
        for ext in ("png", "pdf"):
            fig.savefig(folder / f"{name}.{ext}", dpi=150)
        plt.close(fig)
    print(f"Saved {len(doc['children'])} figures to {folder}", flush=True)


def load_document(path):
    return parse_document(path.read_text(encoding="utf-8"))


def parse_document(text):
    try:
        return json.loads(text)
    except json.JSONDecodeError:
        # AnalyticalPlot.kt used Python tuples, single quotes and trailing commas.
        return ast.literal_eval(text)


def watch(path, folder, sync=None):
    def version():
        try:
            info = path.stat()
            return info.st_ino, info.st_mtime_ns, info.st_size
        except FileNotFoundError:
            return None

    # A manual watcher also renders an existing file. A launcher-owned watcher
    # only processes publications made after it has signalled readiness.
    last = None
    if sync is not None:
        last = version()
        (sync / "ready").touch()
    print(f"Watching {path}", flush=True)
    while True:
        stamp = version()
        if stamp is not None and stamp != last:
            try:
                payload = path.read_bytes()
                doc = parse_document(payload.decode("utf-8"))
            except (FileNotFoundError, ValueError, SyntaxError):
                # Manual writers can update the file in place. The Java and
                # Python launchers publish complete documents by atomic rename.
                if sync is not None:
                    raise
            else:
                render(doc, folder)
                last = stamp
                if sync is not None:
                    (sync / hashlib.sha256(payload).hexdigest()).touch()
        time.sleep(0.2)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--input", type=Path, default=Path("."))
    parser.add_argument(
        "--config", type=Path, default=Path("src/main/resources/config/paper.json")
    )
    parser.add_argument("--output", type=Path, default=Path("../plot/dist"))
    mode = parser.add_mutually_exclusive_group()
    mode.add_argument("--theory-only", action="store_true")
    mode.add_argument("--watch", action="store_true")
    mode.add_argument("--render", action="store_true")
    parser.add_argument("--data-only", action="store_true")
    parser.add_argument("--sync-dir", type=Path, help=argparse.SUPPRESS)
    args = parser.parse_args()
    path = args.output.parent / "last-plot-data.json"
    if args.watch:
        watch(path, args.output, args.sync_dir)
        return
    if not args.render:
        if args.theory_only:
            doc = document(analytical_children(), True)
        else:
            config = json.loads(args.config.read_text())
            data = read(args.input, config["rounds"])
            if data.empty:
                parser.error(f"No usable TXT journals in {args.input/'dist'}")
            if config.get("simpleTest"):
                children = (
                    experiment_child(*row) for row in paper_curves(data, config)
                )
            else:
                children = []
                for metric, title in METRICS.items():
                    means = (
                        data.groupby(["pairs", "algorithm"])[metric].mean().unstack()
                    )
                    children.append(
                        experiment_child(
                            metric + "-pairs",
                            AXES["pairs"],
                            title,
                            {a: (means.index, means[a]) for a in means},
                        )
                    )
            doc = document(children)
        publish(path, doc)
        print(f"Wrote {path}")
    if not args.data_only:
        render(load_document(path), args.output)


if __name__ == "__main__":
    main()
