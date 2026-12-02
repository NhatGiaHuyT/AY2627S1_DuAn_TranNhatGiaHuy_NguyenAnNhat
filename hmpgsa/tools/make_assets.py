"""Merge results/*.jsonl, write summary tables (results/summary_*.md) and figures (figures/*.png).

    python3 tools/make_assets.py            (needs: scipy, matplotlib)
"""
import glob, io, json, os, sys
from collections import defaultdict
from statistics import mean, stdev

sys.path.insert(0, os.path.dirname(__file__))
from analyze import analyse  # noqa: E402

import matplotlib
matplotlib.use("Agg")
import matplotlib.pyplot as plt  # noqa: E402

os.makedirs("results/merged", exist_ok=True)
os.makedirs("figures", exist_ok=True)
GROUPS = {"main": "unguided_v2", "pairs": "unguided_v2", "mdl": "unguided_v2"}
TITLES = {"main": "HMP objective, sizes 2-5", "pairs": "HMP objective, pairs only", "mdl": "two-part MDL objective, sizes 2-5"}
DS = ["led7", "tictactoe", "themealdb", "requirements", "stackoverflow"]
BARS = [("hmp_sa", "HMP-SA (corrected)"), ("unguided_v2", "unguided"), ("prior_only_v2", "static prior"),
        ("C_size_v2", "C (op,size) memory"), ("residual_prior_k5", "residual prior k=5")]


def read(path):
    return [json.loads(l) for l in open(path) if l.strip()]


def merge(group):
    rows = []
    for f in sorted(glob.glob(f"results/{group}_*.jsonl")):
        rows += read(f)
    with open(f"results/merged/{group}.jsonl", "w") as fh:
        for r in rows:
            fh.write(json.dumps(r) + "\n")
    return rows


def summaries():
    out = {}
    for g, ref in GROUPS.items():
        rows = merge(g)
        out[g] = rows
        buf = io.StringIO()
        analyse(f"results/merged/{g}.jsonl", ref, out=buf)
        open(f"results/summary_{g}.md", "w").write(buf.getvalue())
    return out


def stat(rows, ds, arm, key="phase1"):
    x = [100 * r[key] / r["s0"] for r in rows if r["dataset"] == ds and r["arm"] == arm and key in r]
    return (mean(x), stdev(x) if len(x) > 1 else 0.0, len(x)) if x else None


def headline(groups):
    fig, axes = plt.subplots(1, 3, figsize=(15, 4))
    for ax, g in zip(axes, GROUPS):
        rows = groups[g]
        dss = [d for d in DS if any(r["dataset"] == d for r in rows)]
        w = 0.8 / len(BARS)
        for k, (arm, lab) in enumerate(BARS):
            vals = [stat(rows, d, arm) for d in dss]
            ax.bar([i + (k - len(BARS) / 2 + 0.5) * w for i in range(len(dss))], [v[0] if v else 0 for v in vals], w,
                   yerr=[v[1] if v else 0 for v in vals], capsize=1.5, label=lab)
        ax.set_xticks(range(len(dss))); ax.set_xticklabels(dss, fontsize=8); ax.set_title(TITLES[g], fontsize=10)
        ax.set_ylabel("best score, % of raw size (lower = better)" if g == "main" else "")
    axes[0].legend(fontsize=7)
    fig.suptitle("Java implementation: 1000 evaluations, mean +- sd over seeds (Stack Overflow: 5 seeds)", fontsize=10)
    fig.tight_layout(); fig.savefig("figures/fig_java_headline.png", dpi=150); plt.close(fig)


def curves(rows, name):
    dss = [d for d in DS if any(r["dataset"] == d for r in rows)]
    fig, axes = plt.subplots(1, len(dss), figsize=(3.6 * len(dss), 3.4))
    for ax, ds in zip(axes if len(dss) > 1 else [axes], dss):
        for arm, lab in BARS:
            tr = [r["trace"] for r in rows if r["dataset"] == ds and r["arm"] == arm]
            if not tr:
                continue
            s0 = next(r["s0"] for r in rows if r["dataset"] == ds)
            L = min(len(t) for t in tr)
            ax.plot(range(1, L + 1), [100 * mean(t[i] for t in tr) / s0 for i in range(L)], label=lab)
        ax.set_title(ds, fontsize=9); ax.set_xlabel("evaluations")
    axes[0].set_ylabel("best-so-far, % of raw size"); axes[0].legend(fontsize=6)
    fig.tight_layout(); fig.savefig(f"figures/fig_java_curves_{name}.png", dpi=140); plt.close(fig)


def flips():
    base = merge("main")
    rows = []
    for f in sorted(glob.glob("results/flips2_*.jsonl")):
        rows += read(f)
    lines = ["| dataset | HMP-SA flips=1 phase-1 % | flips=2 phase-1 % | flips=1 +phase 2 % | flips=2 +phase 2 % |", "|---|---|---|---|---|"]
    for ds in ["led7", "tictactoe", "themealdb"]:
        a, b = stat(base, ds, "hmp_sa"), stat(rows, ds, "hmp_sa")
        a2, b2 = stat(base, ds, "hmp_sa", "with_phase2"), stat(rows, ds, "hmp_sa", "with_phase2")
        if a and b:
            lines.append(f"| {ds} | {a[0]:.2f} ± {a[1]:.2f} | {b[0]:.2f} ± {b[1]:.2f} | {a2[0]:.2f} ± {a2[1]:.2f} | {b2[0]:.2f} ± {b2[1]:.2f} |")
    open("results/summary_flips.md", "w").write("\n".join(lines) + "\n")


def wallclock(groups):
    lines = ["| setting | dataset | " + " | ".join(l for _, l in BARS) + " |", "|---|---|" + "---|" * len(BARS)]
    for g in GROUPS:
        for ds in DS:
            vals = []
            for arm, _ in BARS:
                x = [r["seconds"] for r in groups[g] if r["dataset"] == ds and r["arm"] == arm]
                vals.append(f"{mean(x):.2f}" if x else "-")
            if any(v != "-" for v in vals):
                lines.append(f"| {g} | {ds} | " + " | ".join(vals) + " |")
    open("results/summary_seconds_per_run.md", "w").write("\n".join(lines) + "\n")


if __name__ == "__main__":
    groups = summaries()
    headline(groups)
    for g in GROUPS:
        curves(groups[g], g)
    flips(); wallclock(groups)
    print("assets rebuilt")
