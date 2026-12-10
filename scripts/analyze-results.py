#!/usr/bin/env python3
"""Summarize JMH JSON; optionally generate PDF figures (matplotlib required)."""
import argparse
import csv
import json
import math
from pathlib import Path


def finite_number(value):
    try:
        number = float(value)
        return number if math.isfinite(number) else None
    except (ValueError, TypeError):
        return None


def read_results(directory):
    rows = []
    for scenario in ("successive", "grouped"):
        data = json.loads((directory / f"{scenario}.json").read_text())
        if not data:
            raise ValueError(f"Empty benchmark result: {scenario}")
        for entry in data:
            metric = entry["primaryMetric"]
            gc = entry.get("secondaryMetrics", {}).get("gc.alloc.rate.norm", {})
            if metric["scoreUnit"] != "ms/op":
                raise ValueError(f"Expected ms/op, got {metric['scoreUnit']}")
            if gc.get("scoreUnit") != "B/op":
                raise ValueError("Missing normalized GC allocation metric in B/op")
            size = int(entry["params"]["modelSize"])
            phases = int(entry["params"]["phases"])
            rows.append(dict(scenario=scenario, persons=size, phases=phases,
                             model_copy_passes=2 * phases + 1,
                             attribute_transformations=size * (phases if scenario == "successive" else 8),
                             ms_per_op=finite_number(metric["score"]),
                             ms_error=finite_number(metric.get("scoreError")),
                             bytes_per_op=finite_number(gc["score"]),
                             bytes_error=finite_number(gc.get("scoreError"))))
    if len({(r['scenario'], r['persons'], r['phases']) for r in rows}) != len(rows):
        raise ValueError("Duplicate parameter combinations")
    if any(r['ms_per_op'] is None or r['bytes_per_op'] is None for r in rows):
        raise ValueError("Non-finite primary metric or allocation score")
    return sorted(rows, key=lambda r: (r['scenario'], r['persons'], r['phases']))


def write_summary(directory, rows):
    baselines = {(r['scenario'], r['persons']): r['ms_per_op'] for r in rows
                 if r['phases'] == (0 if r['scenario'] == 'successive' else 1)}
    for row in rows:
        base = baselines.get((row['scenario'], row['persons']))
        row['time_relative_to_baseline'] = row['ms_per_op'] / base if base else None
    with (directory / 'summary.csv').open('w', newline='') as stream:
        writer = csv.DictWriter(stream, fieldnames=list(rows[0]))
        writer.writeheader()
        writer.writerows(rows)


def plot(directory, rows):
    import matplotlib.pyplot as plt
    for scenario in ('successive', 'grouped'):
        selected = [r for r in rows if r['scenario'] == scenario]
        for metric, error, ylabel, suffix, scale in (
                ('ms_per_op', 'ms_error', 'Time (ms/op)', 'time', 1),
                ('bytes_per_op', 'bytes_error', 'Allocated memory (MiB/op)', 'allocation', 2**20)):
            fig, ax = plt.subplots(figsize=(6, 3.8), layout='constrained')
            for size in sorted({r['persons'] for r in selected}):
                group = [r for r in selected if r['persons'] == size]
                x = [r['phases'] for r in group]
                y = [r[metric] / scale for r in group]
                line, = ax.plot(x, y, marker='o', label=f'{size:,} persons')
                known = [(a, b, r[error] / scale) for a, b, r in zip(x, y, group) if r[error] is not None]
                if known:
                    ax.errorbar([v[0] for v in known], [v[1] for v in known],
                                yerr=[v[2] for v in known], fmt='none', color=line.get_color(), capsize=3)
            ax.set_xlabel('Intermediate migration phases')
            ax.set_ylabel(ylabel)
            ax.set_xticks(sorted({r['phases'] for r in selected}))
            ax.legend()
            ax.grid(axis='y', alpha=.25)
            fig.savefig(directory / f'{scenario}-{suffix}.pdf')
            plt.close(fig)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('directory', type=Path)
    parser.add_argument('--plots', action='store_true')
    args = parser.parse_args()
    rows = read_results(args.directory)
    write_summary(args.directory, rows)
    if args.plots:
        plot(args.directory, rows)
    print(f'Wrote summary for {len(rows)} parameter combinations')


if __name__ == '__main__':
    main()
