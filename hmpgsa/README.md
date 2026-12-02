# HMP-GSA (Java)

Guided Simulated Annealing for MDL-based itemset mining (code tables), built on the HMP-SA algorithm and cost model of
`HMP_SA_Runner.java`, with the defects listed in `docs/CORRECTIONS.md` fixed. Requires JDK 17+ (tested on 21). No
external libraries.

    ./build.sh                          # compiles to out/   (Windows: javac -d out <all .java files under src>)
    java -cp out hmpgsa.SelfTest data   # 72 checks incl. 184 golden vectors from the Python reference
    java -cp out hmpgsa.Runner --data data/led7.txt --arm hmp_sa,unguided_v2,residual_prior_k5 --seeds 0-9 --evals 1000 \
         --phase2 gated --out results/led7.jsonl --tables results/led7.tsv
    sh scripts/run_experiments.sh       # the full matrix (~25-30 min on one core); resumable per job
    python3 tools/make_assets.py        # summaries + figures (needs scipy, matplotlib)

## Source layout (`src/main/java/hmpgsa`)
| file | role |
|---|---|
| `Dataset` | loader, dense id remap, sparse tidlists |
| `Evaluator`, `CtState`, `Objective` | exact sequential-cover scoring; `HMP` (released cost model) and `MDL` (two-part code) |
| `Move`, `MoveGenerator` | add / remove / replace on the code table; patterns are subsets of real transactions, size >= 2 |
| `PairPrior` | static and residual pair co-occurrence prior |
| `GuidedSearch` | HMP-GSA engine; variants UNGUIDED, PRIOR_ONLY, SUCCESSFUL_FEATURE (A), GOOD_SOLUTION_FREQUENCY (B), MUTATION_FEATURE (C), MUTATION_ITEM, MUTATION_SIZE, RESIDUAL_PRIOR |
| `HmpSa`, `GreedyPairs` | corrected HMP-SA phase 1 and phase 2 |
| `Runner` | CLI; one JSON object per run (dataset, arm, seed, s0, phase1, with_phase2, trace, ...) |

Arm names: `hmp_sa`, `*_legacy` (prototype settings), `*_v2` (corrected settings), `C_item_v2`, `C_size_v2`,
`residual_prior_k5`, `residual_prior_k25`. Options: `--objective hmp|mdl`, `--maxsize N`, `--phase2 none|gated|ungated`,
`--flips 1|2`, `--ops add,remove,replace`.

## Data from the PostgreSQL / Neon database
See `docs/DATABASE.md`: set `HMP_DB_URL`, run `scripts/get_driver.sh` once, then `hmpgsa.DbTool list` to see the tables and
`hmpgsa.Runner --db-table ...` to run on them. No credentials are stored in the code.

## Data
`data/`: led7, tictactoe, themealdb, requirements, stackoverflow (200,000 transactions, 1-based ids; remapped internally).
One transaction per line, integer items; `#`, `%`, `@` lines and SPMF `#SUP:` suffixes are ignored.

## Results
`docs/FINDINGS_JAVA.md` (tables, significance, caveats), `results/` (raw runs and summaries), `figures/`.
`tools/make_golden.py` regenerates the golden vectors from the Python reference evaluator (needs the Python package).
Maven/Gradle files are not provided (the build was developed offline).
