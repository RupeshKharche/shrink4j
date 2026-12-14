# Benchmarks

Full setup and results for the summary in the [README](../README.md). These numbers are a snapshot,
not a general performance claim.

## Reproduce

```bash
./mvnw -B install -DskipTests
./mvnw -B -f benchmarks/pom.xml package
java -jar benchmarks/target/benchmarks.jar
java -cp benchmarks/target/benchmarks.jar \
    io.github.rupeshkharche.shrink4j.benchmarks.CompressionReport
```

## Setup

- **Codebase:** commit `49c1126` (`0.1.0-SNAPSHOT`), JMH **1.37**, OpenJDK **21.0.13.1** (Debian
  build), `-Xms1g -Xmx1g`.
- **Host:** WSL2 Debian on an 11th Gen Intel Core i7-11800H, 16 logical CPUs, 7.6 GiB RAM. The host
  was shared and not tuned: no CPU pinning, no fixed frequency, no isolation. Treat absolute times as
  indicative; ratios are more stable than milliseconds.
- **JMH:** average time, one thread, **3 warmup iterations x 1 s**, **5 measurement iterations x 1
  s**, **2 forks** (10 measurements per benchmark). Each operation processes the complete dataset.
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

| Dataset      | Gorilla encode | Gorilla decode | ALP encode      | ALP decode |
|--------------|---------------:|---------------:|----------------:|-----------:|
| `prices`     | 5.490 ± 0.310  | 4.571 ± 0.446  | 166.067 ± 5.959 |  1.446 ± 0.038 |
| `sensor`     | 5.612 ± 0.036  | 5.736 ± 0.052  | 168.513 ± 17.087 | 5.023 ± 0.112 |
| `scientific` | 3.522 ± 0.062  | 3.874 ± 0.030  | 140.842 ± 4.253 |  2.813 ± 0.030 |
| `random`     | 5.341 ± 0.048  | 5.323 ± 0.063  | 140.963 ± 6.915 |  6.480 ± 0.571 |
| `timestamps` | 1.798 ± 0.009  | 1.511 ± 0.018  | —               | —          |

## What the results show

- **ALP wins compression on decimal-friendly data.** `prices` compresses **5.51x** with ALP versus
  **1.17x** with Gorilla; `scientific` is **2.17x** versus **1.83x**.
- **Gorilla wins `sensor`, but only barely:** **1.17x** versus **1.05x**. Sensor noise destroys exact
  decimal scaling, so ALP has to store many exceptions or wide integers.
- **Both codecs struggle on `random`.** Gorilla reaches **1.09x**; ALP **expands** the data to
  **0.86x** because arbitrary bit patterns become exceptions and metadata. Uniform random doubles are
  close to incompressible for these schemes.
- **ALP encoding is the major weak point.** It takes **141–169 ms** per 200,000 values (about
  **1.2–1.4 Mvalues/s**), versus **3.5–5.6 ms** for Gorilla (about **36–57 Mvalues/s**). The v0.1
  encoder evaluates all 190 `(e, f)` pairs on every 1024-value vector, so the exhaustive search
  dominates. This is expected for v0.1; any optimization must be justified separately and no
  SIMD/Vector API is used.
- **ALP decoding is fast on narrow encodings** (`prices` 1.45 ms, `scientific` 2.81 ms) but slower
  when vectors are wide or exception-heavy (`sensor` 5.02 ms, `random` 6.48 ms).
- **Gorilla timestamps compress well:** **7.06x**, with encode/decode at **1.80/1.51 ms** (about
  **111/132 Mvalues/s**).

The table is the complete full JMH run; no full runs were discarded or cherry-picked. A short
one-iteration run was used only to verify the benchmark harness before the measured run. These are not
a general performance claim and will vary with hardware, JVM, and data.
