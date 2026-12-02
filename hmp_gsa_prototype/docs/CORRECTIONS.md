# Corrections relative to the released HMP_SA_Runner.java and the Python prototype

"Released code" = `HMP_SA_Runner.java` as supplied with the project. The HMP paper text itself was not available to
this work, so "faithful" below always means faithful to the released code and to the project's midterm report.

| # | Where | Problem | What this implementation does | Evidence |
|---|---|---|---|---|
| C1 | Java `itemToIndex(getWeightedRandomItem())` | An item is turned into its index and the index is used as an item. Correct only if ids are exactly 0..m-1 (Stack Overflow export is 1-based). | `Dataset` remaps any ids to dense 0..m-1 once; all search code uses dense ids; output maps back. | `SelfTest.idRemapping`: scores identical for 1-based and sparse ids. |
| C2 | Java `generateTwoFlipNeighborPattern` | Only one of the two sampled items is used (one flip). | `HmpSa.Config.flips` (default 1 = released behaviour, 2 = what the name says). | `results/summary_flips.md`: no consistent gain from 2 flips. |
| C3 | Java `deleteAndCalculateSizeInBits(modifiedDatabase, ...)` | Candidates are scored on the already-stripped database, so the model cost of previously accepted patterns is not counted. | Candidates are scored by the exact table score on the original database (`Evaluator.append`). | Python reference agreement (golden vectors). |
| C4 | Java phase 2 | Every top co-occurrence pair is added without checking the score; a count-1 pair costs 1 bit more than it saves. | `GreedyPairs` with `gated=true`: a pair is kept only if the exact score strictly decreases. `--phase2 ungated` reproduces the old behaviour. | `SelfTest.greedyPairs`. |
| C5 | Cost model | Using a pattern costs 0 bits in the data part, so singletons give almost free compression (led7: all 24 singletons -> 0.12% of raw). | Singletons are never proposed (as in the released code). A second objective `MDL` (usage-based Shannon codes, standard singleton table, standard cover order) is provided to show conclusions do not depend on this cost model. | Section 3 of FINDINGS. |
| C6 | Python v1 `mdl.py` | Code bits read from a size<=2 support index, so patterns of size>=3 were free; singletons proposed. | Replaced; usage-based code bits for every size. | Golden vectors. |
| C7 | Python v1 engine | Temperature applied to deltas in bits (never accepts worse moves); lazy init + decay-to-zero gives unseen keys a novelty bonus; reinforcement scale mismatch; prior weight 1e-9 for |p|>=3 (size bias). | `GuidedSearch.Config.corrected()`: relative temperature, decay toward W0, neutral unseen weight, unit-free reinforcement. `legacy()` keeps the v1 behaviour for comparison. | Ablation in the Python findings; Java arms `*_legacy` vs `*_v2`. |
| C8 | Search budget | HMP-SA and GSA were not comparable. | Both stop at an evaluation budget (candidate evaluations). | `Runner --evals`. |

Known remaining differences from the released code: HMP-SA here is a corrected port, not a bit-exact reproduction
(different RNG, exact scoring, optional gate); the temperature schedule of HMP-GSA is linear, HMP-SA's is geometric.
