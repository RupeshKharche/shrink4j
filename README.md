# shrink4j

Pure-Java, **zero-runtime-dependency** lossless compression codecs for numeric data, behind one
consistent API. Lossless means **bit-exact** for every `double`, including NaN payloads, infinities,
`-0.0`, subnormals, and empty / single-element inputs (compare with `Double.doubleToRawLongBits`).

## Status

**v0.1.0 — alpha.** API is unstable; expect changes before 1.0. Implemented and tested: bit I/O,
Gorilla timestamps, Gorilla XOR values, and ALP decimal vectors. Gorilla values and ALP decoding are
cross-checked against reference implementations. JMH benchmarks are in `benchmarks/`; CI passes on
GitHub Actions.

The next release uses the `io.github.rupeshkharche` Maven group id and Java package. The `v0.1.0`
source tag predates that rename; nothing was ever published under the old `io.github.rupeshk`
coordinates.

## Scope (v0.1)

1. Bit-level writer + reader (foundation).
2. Gorilla: delta-of-delta timestamps + XOR `double` values.
3. ALP (decimal variant only; no ALP_RD): per-vector exponent/factor, integer encoding,
   frame-of-reference + bit-packing, separate exceptions.
4. Shared minimal API: encode/decode `double[]` + `long[]` (timestamps).
5. Correctness tests, incl. cross-checks against reference outputs.
6. JMH benchmarks on a few realistic datasets + honest results in this README.

**Out of scope for v0.1:** FSST, Chimp, Elf, ALP_RD, SIMD / Vector API, framing / file formats,
Parquet integration, any UI.

## Requirements

- **Java 21** (LTS), **Maven 3.9.9+** (wrapper included), zero runtime dependencies.

## Build / test / format

```bash
./mvnw -B clean verify     # compile + test + Spotless check
./mvnw spotless:apply      # auto-format (4-space, google-java-format AOSP)
./mvnw spotless:check      # format check
```

Style: **4-space indent**, `.editorconfig`, Spotless `google-java-format` **AOSP**.

## Usage

```java
import io.github.rupeshkharche.shrink4j.DoubleCodec;
import io.github.rupeshkharche.shrink4j.LongCodec;
import io.github.rupeshkharche.shrink4j.alp.AlpCodec;
import io.github.rupeshkharche.shrink4j.gorilla.GorillaTimestampCodec;
import io.github.rupeshkharche.shrink4j.gorilla.GorillaValueCodec;

// Gorilla XOR-encoded double values.
DoubleCodec gorilla = new GorillaValueCodec();
byte[] valueBytes = gorilla.encode(temperatures);
double[] restoredValues = gorilla.decode(valueBytes);

// Gorilla delta-of-delta timestamps.
LongCodec timestamps = new GorillaTimestampCodec();
byte[] timeBytes = timestamps.encode(times);
long[] restoredTimes = timestamps.decode(timeBytes);

// ALP decimal vectors.
DoubleCodec alp = new AlpCodec();
byte[] decimalBytes = alp.encode(prices);
double[] restoredPrices = alp.decode(decimalBytes);
```

Every codec is stateless and one-shot: `encode` produces a self-contained byte array, and `decode`
validates it before allocating the result. All streams start with a 6-byte header (codec id, format
version, 32-bit value count). The current format version is **2**; version 1 streams are rejected.

The wire formats are shrink4j-specific. Gorilla timestamps and ALP streams are **not** byte-compatible
with the reference implementations, Parquet, or FastLanes; the guarantee is only that decoded values
match the original raw 64-bit patterns. Gorilla value streams use the same XOR value-bit layout as
`dgryski/go-tsz` (meaningful-length field `0` means 64), but the complete byte streams differ because
shrink4j adds its own header and does not interleave timestamps.

## Cross-validation (v0.1)

- **Gorilla values:** value-bit vectors from `dgryski/go-tsz` commit
  `03b7d791f4fe79270d114e1ea6929332dbf028b7`. First-value bits, XOR control/window bits, and decoded
  raw patterns match. Full streams differ by design (header + no interleaved timestamps).
- **ALP:** compared with `cwida/ALP` commit `31ca0ed11c93c99d3f5b5c30e01a3e1c3832d3ce`. Reference
  and shrink4j decode the compared ALP vectors with zero raw-bit mismatches. The `cents` vector also
  matches the selected `(e, f)`, exception count, FOR base, bit width, and all 1024 encoded integers.
  Pair selection can differ because the reference samples rowgroups and prefers larger equivalent
  pairs on ties; exception sets can differ when a pair is not exactly equivalent. The reference's
  ALP_RD fallback is out of scope. Byte identity is not possible: custom header/layout, FastLanes
  packing, 16-bit vs 10-bit exception positions, and no ALP_RD.

These comparisons are regression tests, not a claim of general byte compatibility.

## Benchmarks

Benchmarks live in the standalone `benchmarks/` Maven project (JMH 1.37, shaded executable JAR). They
are not part of the library build and do not add runtime dependencies to `shrink4j`.

```bash
./mvnw -B install -DskipTests
./mvnw -B -f benchmarks/pom.xml package
java -jar benchmarks/target/benchmarks.jar
java -cp benchmarks/target/benchmarks.jar \
    io.github.rupeshkharche.shrink4j.benchmarks.CompressionReport
```

### Setup

- **Codebase:** commit `49c1126` (`0.1.0-SNAPSHOT`), JMH **1.37**, OpenJDK **21.0.13.1** (Debian
  build), `-Xms1g -Xmx1g`.
- **Host:** WSL2 Debian on an 11th Gen Intel Core i7-11800H, 16 logical CPUs, 7.6 GiB RAM. The host
  was shared and not tuned: no CPU pinning, no fixed frequency, no isolation. Treat absolute times as
  indicative; ratios are more stable than milliseconds.
- **JMH:** average time, one thread, **3 warmup iterations × 1 s**, **5 measurement iterations × 1 s**,
  **2 forks** (10 measurements per benchmark). Each operation processes the complete dataset.
  Allocation is included in the measured op; dataset generation and the encoded inputs used by the
  decode benchmarks happen during setup.
- **Datasets:** 200,000 values each, generated deterministically in `BenchmarkDatasets`: `prices`
  (two-decimal trend/seasonality plus noise), `sensor` (smooth signal plus low-amplitude noise),
  `scientific` (high-precision values with tiny perturbations), and `random` (uniform `[0, 1)`).
  Timestamps are 200,000 millisecond values with jitter and periodic gaps. All datasets are
  synthetic; no external dataset or dataset license is involved.
- **Date:** 2026-12-13.

Compression ratio is original bytes / encoded bytes, so higher is better. Original size is
1,600,000 bytes for each 200,000-value dataset.

| Dataset      | Gorilla bytes | Gorilla ratio | ALP bytes | ALP ratio |
|--------------|--------------:|--------------:|----------:|----------:|
| `prices`     |     1,366,948 |         1.170 |   290,532 |     5.507 |
| `sensor`     |     1,373,530 |         1.165 | 1,530,295 |     1.046 |
| `scientific` |       874,999 |         1.829 |   736,799 |     2.172 |
| `random`     |     1,469,360 |         1.089 | 1,851,039 |     0.864 |
| `timestamps` |       226,510 |         7.064 |         — |         — |

Speed is average time per whole-array operation in **ms/op** (lower is better), with the JMH error
estimate. At 200,000 values per operation, throughput in Mvalues/s is `200 / (ms/op)`; for example,
5.0 ms/op is about 40 Mvalues/s.

| Dataset      | Gorilla encode | Gorilla decode | ALP encode   | ALP decode |
|--------------|---------------:|---------------:|-------------:|-----------:|
| `prices`     | 5.490 ± 0.310  | 4.571 ± 0.446  | 166.067 ± 5.959 | 1.446 ± 0.038 |
| `sensor`     | 5.612 ± 0.036  | 5.736 ± 0.052  | 168.513 ± 17.087 | 5.023 ± 0.112 |
| `scientific` | 3.522 ± 0.062  | 3.874 ± 0.030  | 140.842 ± 4.253 | 2.813 ± 0.030 |
| `random`     | 5.341 ± 0.048  | 5.323 ± 0.063  | 140.963 ± 6.915 | 6.480 ± 0.571 |
| `timestamps` | 1.798 ± 0.009  | 1.511 ± 0.018  | —            | —          |

### What the results show

- **ALP wins compression on decimal-friendly data.** `prices` compresses **5.51×** with ALP versus
  **1.17×** with Gorilla; `scientific` is **2.17×** versus **1.83×**.
- **Gorilla wins `sensor`, but only barely:** **1.17×** versus **1.05×**. Sensor noise destroys exact
  decimal scaling, so ALP has to store many exceptions or wide integers.
- **Both codecs struggle on `random`.** Gorilla reaches **1.09×**; ALP **expands** the data to
  **0.86×** because arbitrary bit patterns become exceptions and metadata. Uniform random doubles are
  close to incompressible for these schemes.
- **ALP encoding is the major weak point.** It takes **141–169 ms** per 200,000 values
  (about **1.2–1.4 Mvalues/s**), versus **3.5–5.6 ms** for Gorilla (about **36–57 Mvalues/s**). The
  v0.1 encoder evaluates all 190 `(e, f)` pairs on every 1024-value vector, so the exhaustive search
  dominates. This is expected for v0.1; any optimization must be justified separately and no
  SIMD/Vector API is used.
- **ALP decoding is fast on narrow encodings** (`prices` 1.45 ms, `scientific` 2.81 ms) but slower
  when vectors are wide or exception-heavy (`sensor` 5.02 ms, `random` 6.48 ms).
- **Gorilla timestamps compress well:** **7.06×**, with encode/decode at **1.80/1.51 ms**
  (about **111/132 Mvalues/s**).

The table is the complete full JMH run; no full runs were discarded or cherry-picked. A short
one-iteration run was used only to verify the benchmark harness before the measured run. These are
not a general performance claim and will vary with hardware, JVM, and data.

## References

- Gorilla: Pelkonen et al., VLDB 2015, §4.1 (timestamps 4.1.1, values 4.1.2).
  https://www.vldb.org/pvldb/vol8/p1816-teller.pdf
- ALP: Afroozeh, Kuffó, Boncz, SIGMOD 2024. https://ir.cwi.nl/pub/33334/33334.pdf
- Reference ALP (C++, MIT): https://github.com/cwida/ALP

## License

**Apache-2.0.** See `LICENSE` + `NOTICE`. Copyright 2026 Rupesh Kharche.
