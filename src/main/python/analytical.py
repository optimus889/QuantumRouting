"""Analytical curves independent of simulation data."""

from math import comb


def tails(p, n, width):
    """Probability of at least j usable channels on every hop, j=1..width."""
    return [
        sum(comb(width, i) * p**i * (1 - p) ** (width - i) for i in range(j, width + 1))
        ** n
        for j in range(1, width + 1)
    ]


def two_paths(p, hops, factor):
    t = 1 - p
    one = 2 * p * t
    for k in range(2, hops + 1):
        one = one * (1 - t * t) + p ** (2 * k - 2) * 2 * p * t
    return one * factor + 2 * p ** (2 * hops) * (
        factor * factor + (1 - factor) * factor
    )


def distribution(p, hops):
    """Probabilities of exactly one, two and three end-to-end channels."""
    t = 1 - p
    one, two = 3 * p * t * t, 3 * p * p * t
    for k in range(2, hops + 1):
        full = p ** (3 * k - 3)
        one, two = (
            one * (1 - t**3) + (two + full) * 3 * p * t * t,
            two * (3 * p * p * t + p * p * p) + full * 3 * p * p * t,
        )
    return one, two, p ** (3 * hops)


def three_paths(p, hops, factor):
    one, two, three = distribution(p, hops)
    return (
        one * factor
        + 2 * two * factor * factor
        + 3 * three * factor * factor * factor
        + 2 * 3 * three * factor * factor * (1 - factor)
        + 3 * three * factor * (1 - factor) ** 2
        + 2 * two * factor * (1 - factor)
    )


def curves(q=0.95):
    x = [i / 100 for i in range(101)]
    label = "P(one link success)"
    y = r"E(\# entanglements)"
    factor = q**9
    yield "E-p-2", label, y, x, {
        "Separate": [2 * p * p * q for p in x],
        "Parallel": [2 * p**4 * q + 4 * p * p * (1 - p) * q for p in x],
    }
    yield "E-p-10", label, y, x, {
        "Separate": [2 * p**10 * factor for p in x],
        "Parallel": [two_paths(p, 10, factor) for p in x],
    }
    yield "E-p-10-3", label, y, x, {
        "-1-1-1-": [3 * p**10 * factor for p in x],
        "-1-2-": [p**10 * factor + two_paths(p, 10, factor) for p in x],
        "-3-": [three_paths(p, 10, factor) for p in x],
    }
    dist = [distribution(p, 10) for p in x]
    yield "P-p-10", label, "P", x, {
        "1 path": [r[0] for r in dist],
        "2 paths": [r[1] for r in dist],
        "3 paths": [r[2] for r in dist],
        "paths exist": [r[0] + r[1] + r[2] for r in dist],
    }
    hops = list(range(1, 11))
    for p in (0.6, 0.8, 0.9):
        # AnalyticalPlot uses the fixed q^9 for the first two hop curves.
        yield f"E-hops-{round(p*10):02}", "Number of hops", "EXT", hops, {
            "1-path": [p**n * factor for n in hops],
            "2-path": [p**n * factor + two_paths(p, n, factor) for n in hops],
            "3-path": [three_paths(p, n, q ** (n - 1)) for n in hops],
        }
