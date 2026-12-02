# Findings: HMP-GSA in Java (matched evaluation budget)

Setup: 1000 evaluations per run, patterns of size >= 2, phase-1 best score as % of raw size (lower = better),
10 seeds (Stack Overflow: 5 seeds, 200,000 transactions, 27,957 items), Wilcoxon signed-rank vs `unguided_v2`.
Raw runs: `results/*.jsonl`; tables: `results/summary_*.md`; figures: `figures/`.

## 1. Mean phase-1 score, HMP objective, patterns of size 2..5
| dataset | HMP-SA (corrected) | unguided | static prior | C (op,size) | residual prior k=5 |
|---|---|---|---|---|---|
| led7 | 20.56 | 12.84 | 12.91 | 11.57 | **9.38** |
| tictactoe | 49.43 | 23.22 | 21.94 | 21.12 | **19.03** |
| themealdb | 99.58 | 82.96 | 76.96 | 79.18 | **73.34** |
| requirements | 98.80 | 77.66 | 74.41 | 75.02 | **67.66** |
| stackoverflow | 100.00 | 87.66 | 84.94 | 84.90 | **77.45** |

## 2. Pairs only (removes the pattern-size confound of the static prior)
| dataset | unguided | static prior | C (op,size) | residual prior k=5 |
|---|---|---|---|---|
| led7 | 3.25 | 6.06 | 2.87 | **1.35** |
| tictactoe | 11.47 | 11.87 | 9.61 | **5.53** |
| themealdb | 71.87 | 70.23 | 69.03 | **63.58** |
| requirements | 68.63 | 67.93 | 64.91 | **57.03** |
| stackoverflow | 85.78 | 83.12 | 81.88 | **74.29** |

## 3. Proper two-part MDL objective (usage is not free), sizes 2..5
| dataset | HMP-SA | unguided | static prior | C (op,size) | residual prior k=5 |
|---|---|---|---|---|---|
| led7 | 54.93 | 53.29 | 53.26 | 52.80 | **51.72** |
| tictactoe | 80.27 | 76.62 | 76.59 | 76.57 | **75.77** |
| themealdb | 100.00 | 98.37 | 98.16 | 98.43 | **97.81** |

## 4. What the evidence supports
1. **Residual-aware prior** (co-occurrence recomputed on uncovered data): better than unguided in every dataset and
   setting, 9-10/10 seeds, p <= 0.01 on all 10-seed comparisons (Stack Overflow: 5/5 seeds, p = 0.0625 = the smallest
   value possible with 5 seeds). Large under the HMP objective (e.g. requirements 77.7 -> 67.7, Stack Overflow
   87.7 -> 77.5), small under MDL (0.6-1.6 points). It reaches unguided's final score after 271-706 evaluations
   instead of 1000. It is a state-derived heuristic, not learning from search experience.
2. **Static co-occurrence prior**: not a reliable improvement. With the size confound removed it is significantly
   WORSE than unguided on led7 (6.06 vs 3.25, 0/10 seeds better), no different on tictactoe/requirements, better on
   themealdb. Under MDL no difference.
3. **Variant C with whole-pattern keys equals the static prior**: C_v2 and prior_only_v2 give identical results on
   every dataset (the learned weights are keyed on patterns that are consumed once added, so they are never reused).
4. **Compact (operation,size) memory**: 12 weights; significantly better than unguided on tictactoe, themealdb,
   requirements (both pattern-size settings), borderline on led7 (p = 0.049, sizes 2-5), no effect under MDL.
   A modest, objective-dependent effect.
5. **Corrected HMP-SA is the weakest arm at equal evaluation budget**, and on sparse data its phase 1 finds almost
   nothing (Stack Overflow 100.00%, themealdb 99.58%, requirements 98.80%): random 3-5 item patterns rarely occur in
   short transactions. Phase 2 (greedy pairs) then does nearly all the compression (themealdb 99.58% -> 59.31%).
   Two flips instead of one: no consistent gain (`results/summary_flips.md`).

## 5. Cost and caveats
- The evaluation budget does not count the cost of refreshing the residual prior. Wall-clock per run (HMP objective,
  includes gated phase 2): Stack Overflow 3.1 s unguided vs 77.5 s residual prior (k=5; 72 s pairs-only); requirements
  0.54 vs 6.2 s; small datasets < 1 s either way (`results/summary_seconds_per_run.md`).
- Not tested: residual prior vs plain greedy pairs at equal wall-clock; per-variant hyper-parameter tuning (the
  relative temperature 0.001 -> 2e-5 was tuned on unguided runs in the Python prototype, seeds 100-102, and reused).
- The paper text was not available; "faithful" means faithful to the released Java code (see docs/CORRECTIONS.md).
- Java and Python agree: 184 golden vectors reproduced and 10-seed means within 3 SE (SelfTest).
