# Fertilizer values for agronomist review

The app ships with starting values. **None of them come from a named source.** Please confirm or correct each one and
say where the figure comes from. A manager then enters them as a new policy (Fertilizer page, or
`POST /api/v1/farms/{farmId}/fertilizer/policy`) with your name and the review date.

| Value | Current default | Used for | Confirmed value | Source |
|---|---|---|---|---|
| Minimum curing days, solid | 21 days | release of a solid batch | | |
| Minimum curing days, liquid | 14 days | release of a liquid batch | | |
| Highest temperature, solid | 40 °C | release of a solid batch | | |
| Highest moisture, solid | 50 % | release of a solid batch | | |
| Highest C:N ratio, solid | 25 | release of a solid batch | | |
| Nitrogen lost, solid | 30 % | nitrogen credited to a block | | |
| Nitrogen lost, liquid | 15 % | nitrogen credited to a block | | |

## Open questions

1. Do the N-P-K percentages in batch recipes mean P and K, or P2O5 and K2O? Fertilizer labels often use the oxides.
   Mixing the two would misstate phosphorus and potassium.
2. Is one combined nitrogen loss enough, or should curing loss and field loss be two figures?
3. Liquid batches multiply litres by a percentage, which assumes 1 kg per litre. Is that acceptable?
4. Weighing a batch at release lowers its quantity but keeps its percentages, so P and K drop too. If the weight lost
   is mostly water, should the percentages rise instead?
