"""Read the path journal with the same record boundaries as configs.parseLog."""

from collections import Counter
from pathlib import Path
import re

NUMBERS = re.compile(r"[^0-9]+")
NAME = re.compile(r"(\d+)#(\d+)-([\d.]+)-(\d+)-([\d.]+)-(\d+)-(\d+)-([\w-]+)\.txt")


def parameters(file: Path):
    name = NAME.fullmatch(file.name)
    if not name:
        raise ValueError(f"Unexpected journal name {file}")
    n, round_id, q, k, p, d, pairs, algorithm = name.groups()
    return dict(
        nodes=int(n),
        round=int(round_id),
        q=float(q),
        k=int(k),
        p=float(p),
        degree=int(d),
        pairs=int(pairs),
        algorithm=algorithm,
    )


def record(ops, footer):
    return dict(
        ops=ops,
        footer=footer,
        throughput=0,
        paths=0,
        channels=0,
        successes=set(),
        recoveries=0,
        used=0,
        lengths=[],
        widths=[],
        per_major=[],
        allocated=Counter(),
    )


def parse(stream, *, details=False):
    """Commit the preceding record only at the next unindented line.

    The reference skips the separator itself and continues parsing topology
    lines. Decimal fields can form additional, empty records that still
    contribute to the historical denominator.
    """
    current = None
    footer = False
    for line in stream:
        if line.startswith("-----"):
            footer = True
            continue
        if not line.strip():
            continue
        indent = len(line) - len(line.lstrip(" "))
        if indent == 0:
            if current is not None:
                if not details:
                    del current["ops"]
                current["successes"] = len(current["successes"])
                current["allocated"] = list(current["allocated"].values())
                yield current
            current = None
            fields = NUMBERS.split(line.rstrip("\r\n"))
            if len(fields) % 2 or not all(fields):
                continue
            numbers = list(map(int, fields))
            if any(x > 2147483647 for x in numbers):
                continue
            current = record(list(zip(numbers[::2], numbers[1::2])), footer)
            if details:
                current.update(majorPaths=[], rpCnt=0, rpChannelCnt=0)
            continue
        if current is None:
            continue
        try:
            if indent == 1 and "recovery" in line:
                count = int(NUMBERS.split(line.strip())[-2])
                current["recoveries"] += 1
                if count > 2147483647:
                    raise ValueError("Channel count exceeds Int range")
                if details:
                    current["rpCnt"] += 1
                    current["rpChannelCnt"] += count
                current["channels"] += count
                continue
            values = list(map(int, NUMBERS.split(line.partition("//")[0].strip())[1:]))
            if any(v > 2147483647 for v in values):
                raise ValueError("Path field exceeds Int range")
            if indent == 1:
                if "[" not in line or "]," not in line:
                    raise ValueError("incomplete path")
                width, success = values[-2:]
                path = values[:-2]
                pair = (path[0], path[-1])
                if pair not in current["ops"]:
                    raise ValueError("path does not match a directed request")
                if details:
                    current["majorPaths"].append(
                        dict(
                            path=path,
                            width=width,
                            succ=success,
                            type=(
                                "Offline"
                                if "//" in line and "offline" in line
                                else "Online"
                            ),
                            recoveryPaths=[],
                        )
                    )
                current["throughput"] += success
                current["allocated"][pair] += width
                current["per_major"].append(0)
                if success > 0:
                    current["successes"].add(pair)
                    current["paths"] += 1
            else:
                width, good, taken = values[-3:]
                path = values[:-3]
                if details:
                    current["majorPaths"][-1]["recoveryPaths"].append(
                        dict(path=path, width=width, good=good, taken=taken)
                    )
                current["per_major"][-1] += width
                current["recoveries"] += 1
                current["used"] += taken
                current["lengths"].append(len(path) - 1)
                current["widths"].append(width)
            current["channels"] += width * (len(path) - 1)
        except (IndexError, ValueError):
            current = None


def parse_log(path):
    """Return the original request and path records for an individual log."""
    try:
        with Path(path).open(encoding="utf-8") as stream:
            return list(parse(stream, details=True))
    except (OSError, UnicodeError):
        return []


def records(folder, rounds=None):
    for path in sorted((folder / "dist").glob("*#*.txt")):
        if not NAME.fullmatch(path.name):
            continue
        meta = parameters(path)
        if rounds is not None and not 1 <= meta["round"] <= rounds:
            continue
        try:
            with path.open(encoding="utf-8") as stream:
                for row in parse(stream):
                    yield {**meta, **row}
        except (FileNotFoundError, UnicodeError):
            # A simulation may still be writing the final UTF-8 character.
            continue
