# Wire format

This page describes format version 2 as implemented in shrink4j. The codec classes and the golden-byte
tests are the source of truth; if this page and the code disagree, the code wins.

All streams are one self-contained byte array. Bits are written most-significant-bit first. Unused
low bits of the final byte are zero padding. After the last value, fewer than 8 zero padding bits may
remain; any extra full byte or non-zero padding bit is rejected with `CorruptDataException`.

## Shared header

| Field    | Bits | Value                                                       |
|----------|-----:|-------------------------------------------------------------|
| codec id |    8 | 1 = Gorilla timestamps, 2 = Gorilla values, 3 = ALP          |
| version  |    8 | 2                                                           |
| count    |   32 | number of values, from 0 to `Integer.MAX_VALUE`              |

The header is 48 bits (6 bytes). A count that does not fit in a non-negative `int` is rejected. A
wrong codec id or version is rejected.

## Gorilla timestamps (codec 1)

For a non-empty stream:

1. `values[0]` as raw 64 bits.
2. If `count >= 2`, `values[1] - values[0]` as raw 64 bits.
3. For each later value, the delta of deltas (`D`):

| `D` range        | Prefix | Payload                          |
|------------------|--------|----------------------------------|
| `0`              | `0`    | none                             |
| `[-63, 64]`      | `10`   | 7 bits, `D + 63`                 |
| `[-255, 256]`    | `110`  | 9 bits, `D + 255`                |
| `[-2047, 2048]`  | `1110` | 12 bits, `D + 2047`              |
| otherwise        | `1111` | raw 64 bits, `D`                 |

All timestamp and delta arithmetic is two's-complement `long` wraparound, so every `long[]`
round-trips.

Deviations from Gorilla §4.1.1:

- No 2-hour block origin `t-1`; `t0` is stored raw instead of as a 14-bit delta.
- The first delta is stored raw instead of being implicit in the block scheme.
- The fallback `D` is 64 bits instead of the paper's 32 bits.

These deviations make the format total over all `long[]`, but they also make it byte-incompatible
with paper-compatible Gorilla implementations.

## Gorilla values (codec 2)

For a non-empty stream:

1. `values[0]` as raw 64 bits.
2. For each later value, `xor = raw(values[i]) ^ raw(values[i - 1])`:
   - `xor == 0`: one `0` bit.
   - `xor != 0`: `1`, then either:
     - `0`: reuse the previous window, followed by `length` payload bits; or
     - `1`: new window, followed by a 5-bit leading-zero count, a 6-bit meaningful-bit count, and
       `length` payload bits.

New-window rules:

- The leading-zero count is capped at 31 before it is stored.
- `length = 64 - leading - trailing`, computed from the capped leading count.
- The 6-bit length field stores `length`, except that `0` means 64.
- On decode, `leading + length > 64` is rejected.

Decoding a window:

- `trailing = 64 - leading - length`
- `xor = payload << trailing`
- `current = previous ^ xor`

Reusing a window before one has been defined is rejected. The value-bit layout matches the
`dgryski/go-tsz` encoding, but complete streams are not byte-compatible because shrink4j uses the
shared header and does not interleave timestamps.

## ALP (codec 3)

Values are processed in vectors of up to 1024; the last vector may be shorter. Each vector contains:

| Field             | Bits         | Meaning                                             |
|-------------------|-------------:|-----------------------------------------------------|
| `e`               | 5            | exponent, `0..18`                                   |
| `f`               | 5            | factor, `0..e`                                      |
| `exceptionCount`  | 11           | number of exceptions, `0..n`                        |
| `base`            | 64           | minimum encoded integer, raw `long`                 |
| `width`           | 7            | bits per frame-of-reference delta, `0..64`          |
| packed deltas     | `n * width`  | unsigned `encoded[i] - base`                        |
| exception positions | `exceptionCount * 10` | vector index, `0..n-1`                   |
| exception values  | `exceptionCount * 64` | raw IEEE-754 bits                        |

A width of zero means every encoded integer equals `base`. Decoding maps an encoded integer back to
`(double) encoded * 10^f * 10^-e`. Invalid metadata (`e > 18`, `f > e`, `exceptionCount > n`, `width >
64`), out-of-range positions, and duplicate positions are rejected.

Encoder notes:

- All 190 valid `(e, f)` pairs with `0 <= f <= e <= 18` are evaluated per vector.
- Candidate cost is `74 * exceptionCount + n * width`; ties prefer fewer exceptions, then smaller
  width, then smaller `e`, then smaller `f`.
- Values that cannot be reproduced bit-exactly become exceptions. Their encoded slot holds the first
  valid encoded integer, or `0` if the vector is all exceptions. Exception positions are written in
  ascending order by this encoder.
- Encoded integers are derived with `Math.rint` and validated by raw-bit round-trip, so encoding is
  lossless by construction rather than by decimal formatting.

At most `AlpCodec.MAX_VALUES` (33,554,432) values are accepted. Larger counts are rejected on encode
with `IllegalArgumentException` and on decode with `CorruptDataException`.

## Validation summary

Decoding rejects:

- truncated headers and payloads;
- a wrong codec id or version;
- counts that cannot fit in the remaining bits (minimum-size checks before allocation);
- invalid Gorilla windows or reuse before a window exists;
- invalid ALP metadata, positions, and duplicates;
- trailing full bytes and non-zero padding bits.
