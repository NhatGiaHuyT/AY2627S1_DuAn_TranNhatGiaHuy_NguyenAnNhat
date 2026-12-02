#!/bin/sh
# Full experiment matrix. Each job writes results/<name>.jsonl and is skipped if that file already exists
# (delete it to re-run). Usage: sh scripts/run_experiments.sh [job-prefix ...]   e.g.  sh scripts/run_experiments.sh main_led7
set -e
cd "$(dirname "$0")/.."
[ -d out ] || ./build.sh
mkdir -p results
JAVA="java -Xmx3g -cp out hmpgsa.Runner"
ALL=hmp_sa,unguided_legacy,prior_only_legacy,A_legacy,B_legacy,C_legacy,unguided_v2,prior_only_v2,A_v2,B_v2,C_v2,C_item_v2,C_size_v2,residual_prior_k5,residual_prior_k25
KEY=unguided_v2,prior_only_v2,C_size_v2,residual_prior_k5,residual_prior_k25

job() {  # name, args...
  name=$1; shift
  if [ -n "$FILTER" ] && ! echo " $FILTER " | grep -q " $name "; then return 0; fi
  [ -f results/$name.done ] && { echo "skip $name"; return 0; }
  echo "== $name"; rm -f results/$name.jsonl
  $JAVA "$@" --out results/$name.jsonl --tables results/$name.tables.tsv 2>&1 | grep -v "^  seed" || true
  touch results/$name.done   # only reached if the run was not interrupted (a killed run leaves no .done)
}
FILTER="$*"

# 1. main matrix: HMP objective, patterns of size 2..5, 1000 evaluations, 10 seeds, gated phase 2
for d in led7 tictactoe themealdb requirements; do
  job main_$d --data data/$d.txt --arm $ALL --seeds 0-9 --evals 1000 --maxsize 5 --phase2 gated
done
# 2. pairs-only control (removes the pattern-size confound of the static prior)
for d in led7 tictactoe themealdb requirements; do
  job pairs_$d --data data/$d.txt --arm $KEY --seeds 0-9 --evals 1000 --maxsize 2
done
# 3. proper two-part MDL objective (usage is not free)
for d in led7 tictactoe themealdb; do
  job mdl_$d --data data/$d.txt --arm hmp_sa,unguided_v2,prior_only_v2,C_size_v2,residual_prior_k5,residual_prior_k25 --objective mdl --seeds 0-9 --evals 1000 --maxsize 5
done
# 4. Stack Overflow (200,000 transactions, 27,957 items, 1-based ids)
# (one job per seed so an interrupted run can resume)
for s in 0 1 2 3 4; do
  job main_stackoverflow_s$s --data data/stackoverflow.txt --name stackoverflow --arm hmp_sa,$KEY --seeds $s --evals 1000 --maxsize 5 --phase2 gated
done
for s in 0 1 2 3 4; do
  job pairs_stackoverflow_s$s --data data/stackoverflow.txt --name stackoverflow --arm $KEY --seeds $s --evals 1000 --maxsize 2
done
# 5. two-flip HMP-SA variant (what generateTwoFlipNeighborPattern is named for)
for d in led7 tictactoe themealdb; do
  job flips2_$d --data data/$d.txt --arm hmp_sa --seeds 0-9 --evals 1000 --flips 2 --phase2 gated
done
