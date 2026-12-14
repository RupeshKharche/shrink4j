# shrink4j phases

v0.1 milestone map. **You write all implementation code.** I’m a mentor/reviewer: explain idea → ask what you’d do → you write → you show → honest review. If stuck: question → hint → paper pointer → tiny example. **No complete classes/methods. No skipping tests. One milestone at a time; don’t advance until its gate passes.**

## Global constraints

- **Java 21** baseline (`maven.compiler.release=21`), **Maven 3.9.9** (wrapper pinned `3.9.9`), **JUnit** (`junit-jupiter` **6.1.3**, test scope), **JMH** for benchmarks, **Maven**, **Apache-2.0**.
- **Zero runtime dependencies.**
- **Lossless = bit-exact for every `double`**, incl. NaN payloads, infinities, `-0.0`, subnormals, empty + single-element. Compare `Double.doubleToRawLongBits`, **not `==`**.
- Stable deps only; no `M`/`RC`/`beta`/`alpha`; pinned versions.
- No FSST, Chimp, Elf, ALP_RD, SIMD/Vector API, framing/file formats, Parquet, UI. No optimization before correctness.

## v0.1 scope (nothing more)

1. Bit-level writer + reader.
2. Gorilla delta-of-delta timestamps + XOR `double` values.
3. ALP **decimal variant only** (not ALP_RD): best exponent/factor per vector, integer encoding, frame-of-reference + bit-packing, separate exceptions.
4. Shared minimal API: **encode/decode `double[]` + `long[]`** (timestamps).
5. Correctness suite incl. cross-checks vs reference outputs.
6. JMH on a few realistic datasets + README with honest results incl. where each codec performs poorly.

## Current state (2026-12-14)

- **Released:** `v0.1.0` (tag `v0.1.0`).
- **Complete:** M0 project setup, M1 bit I/O, M2 Gorilla timestamps, M3 Gorilla values, M4 Gorilla cross-check, M5 ALP encode, M6 ALP decode, M7 ALP cross-validation, M8 JMH benchmarks.
- **Gate results:** `./mvnw -B clean verify` → **117 tests**, 0 failures, Spotless clean; Javadoc doclint clean; GitHub Actions CI green.
- **M4 match:** Gorilla value bit segments (first raw value, XOR control/window bits, payloads) are identical to `dgryski/go-tsz` commit `03b7d791f4fe79270d114e1ea6929332dbf028b7` for seven branch-covering vectors. Full streams are not byte-compatible: go-tsz interleaves timestamps and has its own prefix, shrink4j uses the shared header and a values-only stream. Timestamp bytes remain intentionally non-compatible (documented deviations) and are not part of the byte match.
- **M7 match:** compared with `cwida/ALP` commit `31ca0ed11c93c99d3f5b5c30e01a3e1c3832d3ce` using its scalar encoder/decoder and `analyze_ffor` on 1024-value vectors. Reference round-trips decoded with **zero raw-bit mismatches**. `cents` matches the reference pair `(e=14, f=12)`, exception count, FOR base, width, and all 1024 encoded integers. `constant` and `integers` match metadata but not the pair: the reference prefers larger equivalent pairs on ties. `mixed` differs by one exception because the selected pair changes whether `0.1 + 0.2` is exact. `high` has the same 103 exception positions/raw bits but a different scale and base. A thirds vector makes the reference switch to ALP_RD, which is out of scope, so no ALP-decimal reference output exists there. Byte identity is impossible: different header, bit packing (FastLanes vs MSB-first), 16-bit vs 10-bit exception positions, no partial-vector layout, and ALP_RD fallback.
- **M8 results:** standalone `benchmarks/` project, JMH **1.37**, OpenJDK 21.0.13.1, 200,000 values/dataset, 3×1 s warmup + 5×1 s measurement, 2 forks, `-Xms1g -Xmx1g`. Compression ratio: ALP 5.51× vs Gorilla 1.17× on `prices`; 2.17× vs 1.83× on `scientific`; Gorilla 1.17× vs ALP 1.05× on `sensor`; Gorilla 1.09× vs ALP 0.86× on `random`; Gorilla timestamps 7.06×. ALP encoding is the weak point at **141–169 ms per 200k values** (exhaustive 190-pair search); Gorilla encodes/decodes at 3.5–5.7 ms. Full setup, caveats, and all results are in `README.md`; the reported full run was not cherry-picked.
- **Format note:** Gorilla meaningful-length now uses the reference convention (`0` means 64), so the shared header version was bumped to **2**; version 1 streams are rejected. The ALP wire format is frozen at version 2 for v0.1, with fixed golden-byte vectors in `AlpFormatTest`.
- **Next:** post-0.1 work only; no scope expansion inside v0.1.
- **M0:** closed — copyright holder confirmed as Rupesh Kharche; scaffolding committed and pushed; CI green.

## Phases

### M0 — Project setup
- Maven layout; package `io.github.rupeshk.shrink4j` + `.bitio`/`.gorilla`/`.alp`; CI; **Apache-2.0** `LICENSE`+`NOTICE`; README skeleton; **4-space** style + formatting; wrapper; remove starter.
- **Gate:** `./mvnw -B clean verify` green; trivial test runs; **no runtime deps**; formatting check; license/readme/CI present.
- **Current:** **closed**. `./mvnw -B clean verify` is green on **JDK 21** (`javac [debug release 21]`); `mvn dependency:tree` confirms zero runtime dependencies; copyright holder **Rupesh Kharche**; scaffolding committed and pushed; GitHub Actions CI green; `v0.1.0` tagged. `Main.java` removed; codec tests exist (see Current state).

### M1 — Bit writer and reader
- Design hand-rolled bit I/O (no dependency). Define bit order, byte order, padding, EOF/underflow, alignment, capacity growth, `int`/`long` writes, `writeBit(s)`, `readBit(s)`, MSB/LSB order, `flush`, byte output. Round-trip + property tests. Keep API minimal.
- **Gate:** hard tests green: empty, all bit patterns, 0/1 bits, `int`/`long` boundaries, crossing byte boundaries, padding/unused bits, truncation errors, large inputs, randomized round-trip. (Not optimized.)
- **Paper:** none required.

### M2 — Gorilla timestamps (delta-of-delta)
- Encode `long[]` timestamps; first timestamp(s) per scheme; delta-of-delta; variable-length encoding. No assumptions about regular spacing; handle empty/single/two + non-monotonic + extreme `long`s (overflow-safe delta math; define behavior).
- **Gate:** round-trip random + structured + edge cases; test-first from paper examples; no optimization.
- **Paper:** **Gorilla §4.1.1 “Compressing time stamps.”** PDF `https://www.vldb.org/pvldb/vol8/p1816-teller.pdf`; DOI `10.14778/2824032.2824078`.

### M3 — Gorilla values (XOR `double`)
- Raw `long` bits via `Double.doubleToRawLongBits`/`longBitsToDouble`; XOR vs previous; leading/trailing-zero handling; reuse/fallback rules exactly per paper; raw-bit lossless fallback. Preserve NaN payload, ±Inf, ±0.0, subnormals; empty/single.
- **Gate:** round-trip random + structured + edge cases; reconstruct bit-for-bit; no optimization.
- **Paper:** **Gorilla §4.1.2 “Compressing values”** (and §4.1). 

### M4 — Gorilla tests + cross-check
- Round-trips random + structured; all edge cases; reproducible seeds; compare `Double.doubleToRawLongBits`. **Cross-check against another implementation’s output** (define exactly what “match” means; not self-comparison).
- **Gate:** full suite green; cross-check green; then (and only then) consider optimization. No SIMD.
- **Current:** cross-checked against `dgryski/go-tsz` (commit `03b7d791f4fe79270d114e1ea6929332dbf028b7`). Match = identical first-value bits, XOR control/window bits, and decoded raw 64-bit patterns for seven branch-covering vectors; full bytes differ by design (header + no interleaved timestamps). Timestamp byte layout remains intentionally non-compatible (documented in `GorillaTimestampCodec`), so it is not part of the byte match.

### M5 — ALP encode (decimal variant)
- Per-vector best **exponent/factor**; scale to integer; recoverability check; **exception** handling; **frame-of-reference** + **bit-packing**; store exceptions separately; lossless for every `double`. Define vector size; define behavior for empty/single; no ALP_RD.
- **Gate:** encode tests incl. exception-heavy data; exponent/factor choice sanity; no optimization.
- **Paper:** **ALP SIGMOD 2024**, decimal variant. PDF `https://ir.cwi.nl/pub/33334/33334.pdf`; DOI `10.1145/3626717`. Reference **`https://github.com/cwida/ALP`** (C++, MIT).

### M6 — ALP decode + round-trip tests
- Decode inverse; patch exceptions; bit-exact restore. **Tests incl. data where most values become exceptions**, plus NaN payload/Inf/±0.0/subnormals/empty/single; reproducible random; structured decimals + high-precision.
- **Gate:** round-trip suite green; no optimization.

### M7 — Cross-validation vs reference ALP
- Compare against **cwida/ALP reference output**. **First check what reference actually emits** (`src/`, `include/`, `test/`, `PRIMITIVES.md`, `config::VECTOR_SIZE`, FastLanes layout, exception/FOR/packing details). 
- **Caveat:** reference C++ + FastLanes + ALP_RD; **byte-identical output may not be achievable**. Define match: same recovered values **and/or** same chosen exponent/factor + FOR base + bit-width + exception set **and/or** byte-identical stream. Don’t promise byte-identity until verified. Keep honest test; don’t compare value to itself.
- **Gate:** documented cross-validation green vs reference, or explicit note of what can’t match + why. 
- **Current:** cross-validated against `cwida/ALP` commit `31ca0ed11c93c99d3f5b5c30e01a3e1c3832d3ce`. Minimum match is green: reference and shrink4j decode all compared ALP vectors with zero raw-bit mismatches. Strongest observed match is `cents`: same `(e=14, f=12)`, zero exceptions, base `13`, width `17`, and all 1024 encoded integers. `constant`/`integers` match metadata but not the pair because the reference prefers larger equivalent pairs on ties. `mixed` differs by one exception (`0.1 + 0.2` is exact only for shrink4j's pair). `high` keeps the same exception set but uses a different scale/base. `thirds` makes the reference choose ALP_RD (out of scope). Bytes cannot match: custom header/layout, FastLanes packing, 16-bit vs 10-bit positions, no ALP_RD.
- **Source:** `https://github.com/cwida/ALP`; reproducibility `https://ir.cwi.nl/pub/35864/35864.pdf`; `how_to_benchmark_your_dataset.md`; `BENCHMARKING.md`.

### M8 — JMH benchmarks + honest README
- **JMH** (separate `benchmarks` module or `jmh` profile; test/benchmark scope; not runtime dep; pinned stable version at setup). 
- Metrics: **compression ratio + encode speed + decode speed**. A few realistic datasets. `@Benchmark` encode/decode; document setup, warmup, forks, env, version; **no cherry-picking**; report **where each codec performs poorly** + where ALP vs Gorilla wins/loses.
- **Gate:** JMH runs; results recorded; README honest incl. poor cases; **only then** consider optimization (still no SIMD in v0.1).
- **Current:** complete. Standalone `benchmarks/` project with JMH `1.37` and shade `3.6.2`; library runtime dependencies remain zero. Setup: 200,000 values per dataset, 3×1 s warmup, 5×1 s measurement, 2 forks, 1 thread, `-Xms1g -Xmx1g`, OpenJDK 21.0.13.1 on WSL2 (i7-11800H). ALP wins `prices` (5.51× vs 1.17×) and `scientific` (2.17× vs 1.83×); Gorilla wins `sensor` (1.17× vs 1.05×) and `random` (1.09× vs ALP 0.86× expansion); Gorilla timestamps 7.06×. ALP encode is the weak point at 141–169 ms per 200k values versus 3.5–5.7 ms for Gorilla, due to the exhaustive 190-pair search. Full table, environment, and caveats in `README.md`.

## Paper / source reading order

1. **Gorilla §4.1.1** → M2.  
2. **Gorilla §4.1.2** → M3.  
3. M4 independent cross-check.  
4. **ALP paper** + **`cwida/ALP` README** + **reproducibility report** → M5–M7; read reference code before M7.  
5. **JMH docs** at M8 (pin current stable; don’t recall API from memory).

### Gorilla
- *Gorilla: A Fast, Scalable, In-Memory Time Series Database.* Pelkonen et al., PVLDB 8(12), 2015. PDF `https://www.vldb.org/pvldb/vol8/p1816-teller.pdf`; DOI `10.14778/2824032.2824078`. **§4.1 / 4.1.1 / 4.1.2.** Paper CC BY-NC-ND 3.0; don’t copy text. **Only compression; not TSDB.**
- Secondary summaries (prefer paper): `https://blog.acolyer.org/2016/05/03/gorilla-a-fast-scalable-in-memory-time-series-database/`; `https://www.rmarcus.info/dbscholar/papers/hf25a28fca462b8fc`.

### ALP
- *ALP: Adaptive Lossless floating-Point Compression.* Afroozeh, Kuffó, Boncz, SIGMOD 2024. PDF `https://ir.cwi.nl/pub/33334/33334.pdf`; DOI `10.1145/3626717`. **Decimal variant; not ALP_RD.**
- Reference `https://github.com/cwida/ALP` (C++, MIT; source+benchmarks; no simple byte-array API; FastLanes; ALP_RD present but **out of scope**).
- Reproducibility `https://ir.cwi.nl/pub/35864/35864.pdf`; DOI `10.1145/3687998.3717057`.
- Benchmark/reproduce `https://github.com/cwida/ALP/blob/main/how_to_benchmark_your_dataset.md`; `BENCHMARKING.md`; `PRIMITIVES.md`; `publication/`.
- **Not required for v0.1:** FastLanes paper/repo (only if debugging reference packing), Chimp/Chimp128, Elf, PDE/Patas, FSST, Parquet/DuckDB/KuzuDB integrations, Gorilla TSDB features, SIMD.

## Testing discipline (every codec)

- No optimize before correctness. Round-trip; edge cases; structured + randomized reproducible tests; reference cross-check; **test that can actually fail**; don’t compare value to itself; don’t hide failures; don’t fake “done.”
- Lossless check: `Double.doubleToRawLongBits(original) == Double.doubleToRawLongBits(decoded)`.
