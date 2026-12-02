"""Summarise runs.jsonl: tables of mean/std, paired Wilcoxon vs a reference arm, AUC, evals-to-target."""
import json, sys
from collections import defaultdict
from statistics import mean, stdev

try:
    from scipy.stats import wilcoxon
except Exception:  # pragma: no cover
    wilcoxon = None


def load(path):
    return [json.loads(l) for l in open(path)]


def analyse(path, ref="unguided_legacy", out=sys.stdout):
    rows = load(path)
    by = defaultdict(dict)  # (ds, arm) -> seed -> row
    for r in rows:
        by[(r["dataset"], r["arm"])][r["seed"]] = r
    dss = list(dict.fromkeys(r["dataset"] for r in rows))
    arms = list(dict.fromkeys(r["arm"] for r in rows))
    for ds in dss:
        s0 = next(r["s0"] for r in rows if r["dataset"] == ds)
        refrows = by.get((ds, ref))
        if not refrows:
            continue
        target = mean(r["phase1"] for r in refrows.values())  # target = reference's mean final score
        print(f"\n### {ds}  (S0={s0:.0f}, evals-to-target uses {ref} mean = {100*target/s0:.2f}% of S0)\n", file=out)
        print("| arm | phase-1 %S0 mean±sd | best | +phase-2 %S0 mean±sd | AUC (%S0) | evals→target (hit/n) | p vs ref (ph1) | mem entries |", file=out)
        print("|---|---|---|---|---|---|---|---|", file=out)
        for arm in arms:
            rr = by.get((ds, arm))
            if not rr:
                continue
            seeds = sorted(rr)
            p1 = [100 * rr[s]["phase1"] / s0 for s in seeds]
            p2 = [100 * rr[s]["with_phase2"] / s0 for s in seeds if "with_phase2" in rr[s]]
            auc = [100 * mean(rr[s]["trace"]) / s0 for s in seeds]
            hits = []
            for s in seeds:
                tr = rr[s]["trace"]
                k = next((i for i, v in enumerate(tr) if v <= target), None)
                if k is not None:
                    hits.append(k + 1)
            ett = f"{mean(hits):.0f} ({len(hits)}/{len(seeds)})" if hits else f"- (0/{len(seeds)})"
            pv = "-"
            if arm != ref and wilcoxon and set(rr) == set(refrows):
                a = [rr[s]["phase1"] for s in seeds]
                b = [refrows[s]["phase1"] for s in seeds]
                if any(x != y for x, y in zip(a, b)):
                    pv = f"{wilcoxon(a, b).pvalue:.3f}"
                else:
                    pv = "identical"
            sd = lambda x: stdev(x) if len(x) > 1 else 0.0
            mem = mean(rr[s]["memory_entries"] for s in seeds)
            print(f"| {arm} | {mean(p1):.2f} ± {sd(p1):.2f} | {min(p1):.2f} | "
                  f"{(f'{mean(p2):.2f} ± {sd(p2):.2f}' if p2 else '-')} | {mean(auc):.2f} | {ett} | {pv} | {mem:.0f} |", file=out)


if __name__ == "__main__":
    analyse(sys.argv[1], sys.argv[2] if len(sys.argv) > 2 else "unguided_legacy")
