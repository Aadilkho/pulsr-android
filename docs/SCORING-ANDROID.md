# Android scoring

The Android port scores Health Connect data (written by the Zepp app from an Amazfit Helio Strap) with WHOOP's published methodology. Functional forms and constants come from **[openwhoop](https://github.com/scandolo/openwhoop)** (`docs/algorithms.md`), which fitted them against real WHOOP exports from 7 people. This is an independent Kotlin implementation in `android/app/src/main/java/app/pulsr/android/engine/ScoreEngine.kt`. No openwhoop source code is copied.

| Score | Formula | openwhoop's reported fit vs WHOOP |
|---|---|---|
| Recovery | `100·σ(−1.5 + 3.188·Δln HRV − 0.031·ΔRHR − 0.077·Δresp + 2.494·sleepPerf)`, deltas vs an EWMA baseline with a 7-night half-life; calibrated after 3 nights | 8.1 pts mean error |
| Strain | per-minute load by % heart-rate reserve zone (weights 0.315 / 1 / 1 / 1.693 / 4.92 / 10.827, ramp from 20 % HRR), `4.279·ln(1 + load/6.959)`, soft cap above 17; over the sleep-onset → sleep-onset cycle | 1.6 on 0–21 |
| Max HR | Gellish `192 − 0.007·age²`, raised to the 3rd-highest daily peak | — |
| Sleep need | `baseline + 0.946·debt + 3.439·(e^(0.159·strain) − 1)` min | 5.5 min |
| Sleep debt | `0.296·Σ 0.375^k·(need − asleep)` over 5 nights | 15.6 min |
| Sleep performance | `100 − 0.456·(100−sufficiency) − 0.584·(100−efficiency) − 0.271·(100−consistency)` | 3.9 pts |
| Consistency | sleep/wake agreement over 4 days on 5-min slots, `6.334 + 0.811·agreement` | 8.0 pts |
| Strain target | `6.5 + 0.11·recovery ± 1.5` | design |
| Stress | `1 + 0.8·0.55·z_HR` vs a 14-day calm-HR baseline (median, IQR) | design |

## Where Health Connect forces a deviation

- **HRV**: WHOOP weights 5-min RMSSD windows across sleep, with deep sleep ×3. Health Connect only has the few nightly RMSSD values Zepp writes, so we average those.
- **Respiratory rate / RHR** come from Zepp, not derived from RR intervals.
- **Stress** has no per-minute HRV, so the HRV term (0.45 weight) is taken as 0, and "moving" is approximated as ≥ 40 % HRR because there is no per-minute motion.
- **Naps** are not detected separately yet (nap term = 0).

## Other projects reviewed

- [alex-holovach/life](https://github.com/alex-holovach/life): WHOOP 4.0 BLE. Edwards %HRmax strain on its own scale; deliberately no recovery score.
- [ryanbr/noop](https://github.com/ryanbr/noop): hand-weighted z-score recovery and Edwards "Effort" (0–100). PolyForm Noncommercial: reviewed only, no code used.

## Bug found along the way

`floor((x − 0.4)·10)` puts exactly 50 % HRR in zone 0, because `(0.5 − 0.4)·10 = 0.999…` in floating point. We add an epsilon (covered by `zonesAreHeartRateReserve`).

## Body age and pace of aging (our own estimate, not WHOOP-fitted)

- **Body age** = actual age + the sum of per-factor year offsets vs population norms (VO₂ max, resting HR, HRV, sleep duration and consistency, steps, zone 1–2 minutes), over the last 30 days, clamped to ±12 years.
- **Pace of aging** = 1 + the least-squares slope of weekly body age (years per year), shrunk by `span / (span + 1 year)` and clamped to 0.5–1.5×. It needs 26 weeks of history, like WHOOP's 6-month window. Ten weeks of noise once extrapolated to a body age of 5 at 47, which is why the guard exists.
- **In 20 years** = body age + 20 × pace (1× until a pace exists).

## Visual design

Inspired by [Aura](https://github.com/gdorgian/aura) (glass cards, night-sky background, nested rings, coach note). Aura is PolyForm Noncommercial and ships no source; only the visual ideas were used. Typeface: Inter (OFL, `android/third_party/Inter-OFL.txt`).

## Trend alerts ("Worth a look")

Pulsr's own rule, inspired by Bevel's proactive insights; not a WHOOP formula.
For each metric, compare the mean of the last 14 days (at least 7 values) with the
30 days before them (at least 10 values). Raise an alert only when both hold:

- the change is at least a floor that matters in practice (deep sleep 8 min, REM 10 min,
  sleep 20 min, HRV 8 %, resting HR 2 bpm, respiratory rate 0.6 rpm, consistency 7 points,
  bedtime 30 min, steps 15 %, strain 1.5, daytime stress 0.25), and
- it is unusual for you: |recent − prior| ≥ 0.6 × the prior window's day-to-day SD.

At most three are shown, strongest effect first. Up is good for HRV, sleep, deep/REM,
consistency and steps; bad for resting HR, respiratory rate, bedtime (later) and stress;
strain is neutral.

## Coach history

The daily coach note is a pure function of the day's scores, so past notes are regenerated
rather than stored. Each entry shows whether strain landed under, in or over the target, and
the next morning's Recovery. The summary compares next-morning Recovery after on-target
versus over-target days (needs 3 of each), and after workouts you rated RPE 7+ versus 6 or
less (needs 2 of each).

## Data sources

With Auto, heart rate merges every app per minute, sleep keeps the staged/longest record per
night, and overlapping workouts from different apps (> 50 % overlap of the shorter) keep the
copy from the app that logs the most workouts. Choosing an app for a record type keeps only
that app's records (falling back to all if it has none in the range). Steps and calories use
Health Connect's aggregate API, which de-duplicates by its own app priority.
