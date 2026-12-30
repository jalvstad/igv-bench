# AGENTS.md — IGV Recursive Self-Improvement (RSI) Loop

This repository (`igv-bench`) is the automated measurement, profiling, and correctness harness for optimizing [`../igv`](../igv) (`jalvstad/igv`, forked from `igvteam/igv`).

Always read `../igv/AGENTS.md` before modifying IGV code and respect its constraints (minimalist, tightly scoped changes, existing style, zero regressions).

## Layout & Branch Model

```text
<parent>/
├── igv/         # fork of igvteam/igv
└── igv-bench/   # this harness (links ../igv via Gradle includeBuild)
```

- `../igv` default branch is `base` (`upstream/main` + `CLAUDE.md` → `AGENTS.md`).
- Keep `main` synced with `upstream/main`.
- **One isolated branch per optimization** (branched off `base`, e.g., `opt/sam-cigar-elements`). Never bundle unrelated optimizations.
- When preparing an upstream PR to `igvteam/igv:main`, cherry-pick only the optimization commit(s) onto a fresh branch off `upstream/main` so the `AGENTS.md` rename stays local to the fork.
- **Upstream PR submission:** Agents in this project cannot create PRs directly on `igvteam/igv` (the scoped GitHub token only covers `jalvstad/igv` and `jalvstad/igv-bench`). Push the `pr/*` branch to `origin` (`jalvstad/igv`) and give the user a pre-filled GitHub PR link instead:
  `https://github.com/igvteam/igv/compare/main...jalvstad:<branch>?expand=1&title=<url-encoded-title>&body=<url-encoded-body>`

## Core Loop (Discover → Patch → Gate → Measure → Decide)

1. **Discover:** Run `./bench.sh --profile` and read the JFR diagnostic digest (CPU, allocations, locks, I/O) alongside `results.tsv` so you don't repeat failed ideas. Pick the highest-leverage `org.igv.*` hotspot.
2. **Hypothesize & Patch:** Read the cited lines in `../igv` and make **one** minimal, behavior-preserving change on a dedicated branch.
3. **Correctness Gate (Non-Negotiable):**
   - Run `./bench.sh --verify-golden` (fast pixel & data SHA-256 check).
   - Run `./bench.sh --verify` (adds `../igv`'s full `./gradlew test`).
   - Any failure or checksum mismatch → `git reset --hard` in `../igv`, log `REVERTED_CORRECTNESS` in `results.tsv`, and move on.
4. **Measure:** Run `./bench.sh --fast <BenchmarkName>` (JMH with `-prof gc`) comparing against the baseline branch.
   - Prefer deterministic signals (**bytes allocated per op**, call/I/O counts) alongside latency (`ms/op`) when running on shared cloud VMs.
   - For final PR numbers, run `./bench.sh --confirm <BenchmarkName>`.
5. **Decide & Record:**
   - Keep only if the change clearly beats noise (meaningful latency and/or allocation reduction) with no regressions in other benchmarks.
   - Commit the change in `../igv`, append the outcome to `results.tsv`, and re-run `./bench.sh --profile` so the next bottleneck surfaces.
   - Otherwise revert in `../igv` and log `REVERTED_NO_GAIN` in `results.tsv`.

## Evolving the Harness

This loop is meant to improve itself over time:
- When a real user slowdown isn't represented in `BenchScenarios`, add a deterministic scenario (using the checked-in `SEED`) and re-record `golden/baseline.properties` on unmodified `base` before optimizing.
- Keep all fixtures local and deterministic—never hit external hosts like UCSC during benchmarks or tests.
- Stop optimizing a target once top JFR hotspots are dominated by JDK/AWT/htsjdk internals rather than `org.igv.*`.
