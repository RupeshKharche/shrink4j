# shrink4j

[![CI](https://github.com/RupeshKharche/shrink4j/actions/workflows/ci.yml/badge.svg)](https://github.com/RupeshKharche/shrink4j/actions/workflows/ci.yml)
[![Java 21](https://img.shields.io/badge/Java-21-orange.svg)](https://adoptium.net/)
[![License](https://img.shields.io/badge/license-Apache--2.0-blue.svg)](LICENSE)

Lossless, bit-exact compression for `double[]` and `long[]` in pure Java. Zero runtime dependencies,
Java 21.

## Status

**Alpha (v0.1.0).** API and formats may change before 1.0. Not yet published to Maven Central; the
next release uses `io.github.rupeshkharche:shrink4j`. The `v0.1.0` source tag predates that rename,
and nothing was published under the old id. See the
[release notes](https://github.com/RupeshKharche/shrink4j/releases/tag/v0.1.0).

## Quick start

Build and install locally (JDK 21 required):

```bash
./mvnw -B install
```

Then depend on `io.github.rupeshkharche:shrink4j:0.1.0` from your local repository:

```java
import io.github.rupeshkharche.shrink4j.DoubleCodec;
import io.github.rupeshkharche.shrink4j.alp.AlpCodec;

DoubleCodec codec = new AlpCodec();
byte[] encoded = codec.encode(prices);
double[] decoded = codec.decode(encoded); // bit-identical to prices
```

Every codec exposes `encode`/`decode` over whole arrays. Streams are self-contained and start with a
6-byte header.

## Which codec?

| Codec | Input | Use when | Ratio* |
|---|---|---|---:|
| `AlpCodec` | `double[]` | values are decimal-scaled: prices, metrics, money | 0.86–5.51x |
| `GorillaValueCodec` | `double[]` | values are smooth, repeated, or noisy without a decimal pattern | 1.09–1.83x |
| `GorillaTimestampCodec` | `long[]` | timestamps with regular spacing | 7.06x |

\* Original bytes / encoded bytes on the synthetic benchmark datasets. Higher is better; ALP can
expand data below 1x.

## Guarantees

- **Bit-exact.** Decoding restores every raw 64-bit pattern: NaN payloads, `-0.0`, infinities, and
  subnormals. Tests compare `Double.doubleToRawLongBits`, never `==`.
- **Hostile input fails loudly.** Malformed, truncated, or trailing data throws
  `CorruptDataException`; `null` and illegal arguments throw `IllegalArgumentException`.
- **Stateless.** Codec instances hold no state and can be shared.
- **Versioned.** Format version 2; older streams are rejected.

## Benchmarks

200,000 values per dataset, JMH 1.37, OpenJDK 21. Ratios are original / encoded bytes:

| Dataset | Gorilla values | ALP |
|---|---:|---:|
| `prices` | 1.17x | **5.51x** |
| `scientific` | 1.83x | **2.17x** |
| `sensor` | **1.17x** | 1.05x |
| `random` | **1.09x** | 0.86x |
| timestamps | **7.06x** (Gorilla timestamps) | — |

- ALP owns decimal-scaled data, but its encoder is slow: **141–169 ms per 200k values**, versus
  3.5–5.6 ms for Gorilla. The exhaustive 190-pair search per vector dominates.
- Gorilla wins on noisy and random doubles; ALP **expands** random data.
- Full setup, timings, and caveats: [docs/benchmarks.md](docs/benchmarks.md).

## Limitations

- ALP encoding is roughly 30x slower than Gorilla in v0.1; no optimization pass has been applied.
- Only the ALP decimal variant: no ALP_RD, Chimp/Chimp128, Elf, or FSST.
- Formats are shrink4j-specific. Gorilla timestamps and ALP are not byte-compatible with the papers,
  the reference implementations, or Parquet; decoded values are the guarantee.
- ALP streams are capped at 33,554,432 values (`AlpCodec.MAX_VALUES`).

## Documentation

- [Benchmarks](docs/benchmarks.md): full JMH setup, tables, and reproduction commands.
- [Wire format](docs/wire-format.md): headers, codec layouts, and deviations from the papers.
- [Compatibility](docs/compatibility.md): what was cross-checked and what cannot match.

## Build

```bash
./mvnw -B clean verify      # compile + tests + Spotless check
./mvnw spotless:apply       # format
./mvnw -B dependency:tree   # confirm zero runtime dependencies
```

## License

Apache-2.0. Copyright 2026 Rupesh Kharche. See [LICENSE](LICENSE) and [NOTICE](NOTICE).

Papers: [Gorilla](https://www.vldb.org/pvldb/vol8/p1816-teller.pdf) ·
[ALP](https://ir.cwi.nl/pub/33334/33334.pdf). Reference: [cwida/ALP](https://github.com/cwida/ALP).
