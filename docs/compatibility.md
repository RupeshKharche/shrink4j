# Compatibility

The wire formats are shrink4j-specific. This page records what was actually compared and what cannot
match, so compatibility claims stay narrow. The decoded raw 64-bit patterns are the guarantee;
byte-level compatibility is not.

## Gorilla values

Compared with `dgryski/go-tsz` commit `03b7d791f4fe79270d114e1ea6929332dbf028b7` on seven
branch-covering vectors.

- **Match:** first-value bits, XOR control/window bits, and decoded raw 64-bit patterns.
- **Difference:** complete streams are not byte-compatible. go-tsz interleaves timestamps and has its
  own stream prefix; shrink4j uses the shared 48-bit header and a values-only stream.
- **Not covered:** Gorilla timestamp bytes are intentionally different and are not part of this
  comparison.

## ALP

Compared with `cwida/ALP` commit `31ca0ed11c93c99d3f5b5c30e01a3e1c3832d3ce`, using its scalar
encoder/decoder and `analyze_ffor` on 1024-value vectors.

- **Minimum match is green:** the reference and shrink4j decode all compared ALP vectors with zero
  raw-bit mismatches.
- **`cents`:** also matches the selected `(e, f)`, exception count, FOR base, bit width, and all 1024
  encoded integers.
- **`constant` and `integers`:** metadata matches, but the pair does not, because the reference
  prefers larger equivalent pairs on ties.
- **`mixed`:** differs by one exception; the selected pair changes whether `0.1 + 0.2` is exactly
  representable.
- **`high`:** keeps the same exception set, positions, and raw bits, but uses a different scale and
  base.
- **`thirds`:** makes the reference choose ALP_RD, which is out of scope, so there is no ALP-decimal
  reference output to compare.

Byte identity is not possible: different header and layout, FastLanes vs MSB-first packing, 16-bit vs
10-bit exception positions, and no ALP_RD fallback.

## Scope

These comparisons are regression tests, not a claim of general byte compatibility. Only decoded
values are guaranteed. See [wire-format.md](wire-format.md) for the formats themselves.
