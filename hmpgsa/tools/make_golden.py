"""Generate golden vectors from the Python reference evaluator (hmp_gsa/modules/hmp_mdl.py).

Usage (from the directory that contains the python package `hmp_gsa`, with its datasets/derived dirs):
    PYTHONPATH=. python make_golden.py <out_file> <data_dir>
Each line is tab separated; patterns use ORIGINAL item ids, items separated by spaces, patterns by ';'.
    SCORE  dataset objective score table
    PRIOR  dataset a b value
    RPRIOR dataset table a b value
"""
import random, sys
from hmp_gsa.modules.hmp_mdl import HMPCodeTableAdapter
from hmp_gsa.modules.models import Move

out, data_dir = sys.argv[1], sys.argv[2]
rng = random.Random(2026)
files = {"led7": "datasets/led7.txt", "tictactoe": "datasets/tictactoe.txt",
         "themealdb": "datasets/crawling/themealdb.txt", "requirements": "datasets/crawling/requirements.txt"}
lines = []
fmt = lambda tab: ";".join(" ".join(map(str, p)) for p in tab)
for name, path in files.items():
    tx = [tuple(int(x) for x in l.split()) for l in open(path) if l.strip()]
    for obj in ("java_like", "krimp"):
        a = HMPCodeTableAdapter(tx, cooccurrence_path=f"derived/{name}/cooccurrence.csv", objective=obj)
        for _ in range(14):
            table = []
            for _ in range(rng.randint(1, 30)):
                t = rng.choice(tx)
                if len(t) < 2: continue
                p = tuple(sorted(rng.sample(sorted(set(t)), rng.randint(2, min(5, len(set(t)))))))
                if p not in table: table.append(p)
            st = a._make_state(tuple(table))
            lines.append(f"SCORE\t{name}\t{obj}\t{st.score!r}\t{fmt(table)}")
    a = HMPCodeTableAdapter(tx, cooccurrence_path=f"derived/{name}/cooccurrence.csv", objective="java_like")
    prior = a.initial_prior()
    pairs = rng.sample(sorted(prior), min(8, len(prior)))
    for p in pairs:
        lines.append(f"PRIOR\t{name}\t{p[0]} {p[1]}\t{prior[p]!r}")
    s = a.initial_state()
    table = []
    for _ in range(12):
        t = rng.choice(tx)
        if len(set(t)) < 2: continue
        p = tuple(sorted(rng.sample(sorted(set(t)), 2)))
        if p not in table:
            table.append(p); s = a.apply_move(s, Move("add", p))
    rp = a.residual_prior(s)
    for p in rng.sample(sorted(prior), min(10, len(prior))):
        lines.append(f"RPRIOR\t{name}\t{fmt(table)}\t{p[0]} {p[1]}\t{rp[p]!r}")
open(out, "w").write("\n".join(lines) + "\n")
print(len(lines), "vectors")
