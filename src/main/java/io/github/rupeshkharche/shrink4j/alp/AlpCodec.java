package io.github.rupeshkharche.shrink4j.alp;

import io.github.rupeshkharche.shrink4j.CorruptDataException;
import io.github.rupeshkharche.shrink4j.DoubleCodec;
import io.github.rupeshkharche.shrink4j.internal.BitReader;
import io.github.rupeshkharche.shrink4j.internal.BitWriter;
import io.github.rupeshkharche.shrink4j.internal.Format;

/**
 * Lossless ALP decimal-vector codec for {@code double} values (ALP paper, decimal variant).
 *
 * <p>Each stream starts with the shared {@link Format} header. Values are processed in vectors of
 * up to 1024. For each vector the encoder selects an exponent {@code e} and factor {@code f} with
 * {@code 0 <= f <= e <= 18}, converts values to integers, and stores them with frame-of-reference
 * bit packing. Values that cannot be reproduced bit-exactly are stored as raw IEEE-754 exceptions.
 *
 * <p>Each vector contains: 5-bit {@code e}, 5-bit {@code f}, 11-bit exception count, 64-bit base,
 * 7-bit delta width, {@code n * width} packed unsigned deltas, 10-bit exception positions, then
 * 64-bit raw exception values. A width of zero means every encoded integer equals the base. The
 * last vector may be shorter than 1024.
 *
 * <p>This is a shrink4j-specific format. It is not the Parquet ALP layout, the FastLanes layout, or
 * byte-compatible with the {@code cwida/ALP} reference implementation. Only decoded values (and
 * possibly selected parameters) are comparable across implementations. Reference cross-validation
 * confirms bit-exact decoded values; the selected {@code (e, f)} pair can differ because the
 * reference samples rowgroups and prefers larger equivalent pairs on ties.
 *
 * <p>At most {@link #MAX_VALUES} values are accepted. Instances are stateless and safe for
 * concurrent use.
 *
 * @see <a href="https://ir.cwi.nl/pub/33334/33334.pdf">ALP: Adaptive Lossless floating-Point
 *     Compression</a>
 */
public final class AlpCodec implements DoubleCodec {

    /**
     * Maximum number of values accepted by {@link #encode(double[])} and {@link #decode(byte[])}.
     */
    public static final int MAX_VALUES = 1 << 25;

    private static final int CODEC_ID = Format.CODEC_ALP;
    private static final int VECTOR_SIZE = 1024;
    private static final int MAX_EXPONENT = 18;
    private static final int MAX_WIDTH = 64;
    private static final int VECTOR_METADATA_BITS = 92;
    private static final int EXCEPTION_BITS = 10 + 64;
    private static final double TWO_POW_63 = 0x1.0p63;

    /** Correctly rounded powers of ten for {@code 10^0} through {@code 10^18}. */
    private static final double[] POW10 = {
        1e0, 1e1, 1e2, 1e3, 1e4, 1e5, 1e6, 1e7, 1e8, 1e9, 1e10, 1e11, 1e12, 1e13, 1e14, 1e15, 1e16,
        1e17, 1e18
    };

    /** Correctly rounded powers of ten for {@code 10^0} through {@code 10^-18}. */
    private static final double[] POW10_NEG = {
        1e0, 1e-1, 1e-2, 1e-3, 1e-4, 1e-5, 1e-6, 1e-7, 1e-8, 1e-9, 1e-10, 1e-11, 1e-12, 1e-13,
        1e-14, 1e-15, 1e-16, 1e-17, 1e-18
    };

    /** Creates a stateless codec instance. */
    public AlpCodec() {}

    /**
     * Encodes {@code values} losslessly.
     *
     * @param values values to encode; must not be {@code null}
     * @return encoded bytes, never {@code null}
     * @throws IllegalArgumentException if {@code values} is {@code null} or longer than {@link
     *     #MAX_VALUES}
     * @throws IllegalStateException if the output buffer cannot grow enough to hold the result
     */
    @Override
    public byte[] encode(double[] values) {
        if (values == null) {
            throw new IllegalArgumentException("values must not be null");
        }
        if (values.length > MAX_VALUES) {
            throw new IllegalArgumentException("values.length must not exceed " + MAX_VALUES);
        }

        BitWriter writer = new BitWriter();
        Format.writeHeader(writer, CODEC_ID, values.length);

        for (int offset = 0; offset < values.length; offset += VECTOR_SIZE) {
            int n = Math.min(VECTOR_SIZE, values.length - offset);
            encodeVector(values, offset, n, writer);
        }

        return writer.toByteArray();
    }

    /**
     * Decodes a stream written by {@link #encode(double[])}.
     *
     * @param encoded encoded bytes; must not be {@code null}
     * @return decoded values; the length equals the header count
     * @throws IllegalArgumentException if {@code encoded} is {@code null}
     * @throws CorruptDataException if the header or vector metadata is invalid, the count exceeds
     *     {@link #MAX_VALUES}, the payload is truncated, or trailing data or non-zero padding is
     *     present
     */
    @Override
    public double[] decode(byte[] encoded) {
        if (encoded == null) {
            throw new IllegalArgumentException("encoded must not be null");
        }

        BitReader reader = new BitReader(encoded);
        int count = Format.readHeader(reader, CODEC_ID);

        if (count == 0) {
            requireFullyConsumed(reader);
            return new double[0];
        }
        if (count > MAX_VALUES) {
            throw new CorruptDataException(
                    "value count %d exceeds maximum %d".formatted(count, MAX_VALUES));
        }

        long vectorCount = (count + (long) VECTOR_SIZE - 1) / VECTOR_SIZE;
        long minPayloadBits = vectorCount * VECTOR_METADATA_BITS;
        if (reader.bitsRemaining() < minPayloadBits) {
            throw new CorruptDataException(
                    "value count %d exceeds remaining data (%d bits)"
                            .formatted(count, reader.bitsRemaining()));
        }

        double[] values = new double[count];
        int offset = 0;
        while (offset < count) {
            int n = Math.min(VECTOR_SIZE, count - offset);
            decodeVector(reader, values, offset, n);
            offset += n;
        }

        requireFullyConsumed(reader);
        return values;
    }

    private static void encodeVector(double[] values, int offset, int n, BitWriter writer) {
        long[] encoded = new long[n];
        int[] exceptionPositions = new int[n];

        Evaluation best = null;
        for (int e = 0; e <= MAX_EXPONENT; e++) {
            for (int f = 0; f <= e; f++) {
                int exceptionCount =
                        fillEncoded(values, offset, n, e, f, encoded, exceptionPositions);
                long base = minValue(encoded, n);
                int width = computeWidth(encoded, n, base);
                long cost = (long) EXCEPTION_BITS * exceptionCount + (long) n * width;

                Evaluation candidate = new Evaluation(e, f, exceptionCount, width, cost);
                if (best == null || candidate.isBetterThan(best)) {
                    best = candidate;
                }
            }
        }

        int exceptionCount =
                fillEncoded(values, offset, n, best.e, best.f, encoded, exceptionPositions);
        long base = minValue(encoded, n);
        int width = computeWidth(encoded, n, base);

        writer.writeBits(best.e, 5);
        writer.writeBits(best.f, 5);
        writer.writeBits(exceptionCount, 11);
        writer.writeBits(base, 64);
        writer.writeBits(width, 7);

        if (width > 0) {
            for (int i = 0; i < n; i++) {
                writer.writeBits(encoded[i] - base, width);
            }
        }

        for (int i = 0; i < exceptionCount; i++) {
            writer.writeBits(exceptionPositions[i], 10);
        }
        for (int i = 0; i < exceptionCount; i++) {
            double value = values[offset + exceptionPositions[i]];
            writer.writeBits(Double.doubleToRawLongBits(value), 64);
        }
    }

    private static int fillEncoded(
            double[] values, int offset, int n, int e, int f, long[] encoded, int[] positions) {
        int exceptionCount = 0;
        boolean hasValid = false;
        long firstValid = 0L;

        for (int i = 0; i < n; i++) {
            double value = values[offset + i];
            double scaled = value * POW10[e] * POW10_NEG[f];
            if (!isExactlyEncodable(value, scaled, e, f)) {
                positions[exceptionCount++] = i;
                continue;
            }

            long candidate = (long) Math.rint(scaled);
            encoded[i] = candidate;
            if (!hasValid) {
                firstValid = candidate;
                hasValid = true;
            }
        }

        long placeholder = hasValid ? firstValid : 0L;
        for (int i = 0; i < exceptionCount; i++) {
            encoded[positions[i]] = placeholder;
        }
        return exceptionCount;
    }

    private static boolean isExactlyEncodable(double value, double scaled, int e, int f) {
        if (!Double.isFinite(scaled)) {
            return false;
        }

        double rounded = Math.rint(scaled);
        if (rounded < -TWO_POW_63 || rounded >= TWO_POW_63) {
            return false;
        }

        long candidate = (long) rounded;
        double decoded = (double) candidate * POW10[f] * POW10_NEG[e];
        return Double.doubleToRawLongBits(decoded) == Double.doubleToRawLongBits(value);
    }

    private static long minValue(long[] values, int n) {
        long min = values[0];
        for (int i = 1; i < n; i++) {
            min = Math.min(min, values[i]);
        }
        return min;
    }

    private static int computeWidth(long[] encoded, int n, long base) {
        long maxDelta = 0L;
        for (int i = 0; i < n; i++) {
            long delta = encoded[i] - base;
            if (Long.compareUnsigned(delta, maxDelta) > 0) {
                maxDelta = delta;
            }
        }
        return maxDelta == 0L ? 0 : 64 - Long.numberOfLeadingZeros(maxDelta);
    }

    private static void decodeVector(BitReader reader, double[] values, int offset, int n) {
        int e = (int) reader.readBits(5);
        int f = (int) reader.readBits(5);
        int exceptionCount = (int) reader.readBits(11);
        long base = reader.readBits(64);
        int width = (int) reader.readBits(7);

        if (e > MAX_EXPONENT) {
            throw new CorruptDataException("invalid exponent: " + e);
        }
        if (f > e) {
            throw new CorruptDataException("invalid factor %d for exponent %d".formatted(f, e));
        }
        if (exceptionCount > n) {
            throw new CorruptDataException(
                    "exception count %d exceeds vector size %d".formatted(exceptionCount, n));
        }
        if (width > MAX_WIDTH) {
            throw new CorruptDataException("invalid bit width: " + width);
        }

        for (int i = 0; i < n; i++) {
            long encodedValue = base + (width == 0 ? 0L : reader.readBits(width));
            values[offset + i] = (double) encodedValue * POW10[f] * POW10_NEG[e];
        }

        if (exceptionCount == 0) {
            return;
        }

        int[] positions = new int[exceptionCount];
        boolean[] seen = new boolean[n];
        for (int i = 0; i < exceptionCount; i++) {
            int position = (int) reader.readBits(10);
            if (position >= n) {
                throw new CorruptDataException(
                        "exception position %d is outside vector of size %d"
                                .formatted(position, n));
            }
            if (seen[position]) {
                throw new CorruptDataException("duplicate exception position: " + position);
            }
            seen[position] = true;
            positions[i] = position;
        }

        for (int i = 0; i < exceptionCount; i++) {
            long raw = reader.readBits(64);
            values[offset + positions[i]] = Double.longBitsToDouble(raw);
        }
    }

    private static void requireFullyConsumed(BitReader reader) {
        if (reader.bitsRemaining() >= 8) {
            throw new CorruptDataException("trailing data after last value");
        }
        while (reader.bitsRemaining() > 0) {
            if (reader.readBit() != 0) {
                throw new CorruptDataException("non-zero padding bits");
            }
        }
    }

    /** Encoder candidate for one {@code (e, f)} pair. */
    private record Evaluation(int e, int f, int exceptionCount, int width, long cost) {

        /** Returns whether this candidate wins the documented tie-break order. */
        boolean isBetterThan(Evaluation other) {
            if (cost != other.cost) {
                return cost < other.cost;
            }
            if (exceptionCount != other.exceptionCount) {
                return exceptionCount < other.exceptionCount;
            }
            if (width != other.width) {
                return width < other.width;
            }
            if (e != other.e) {
                return e < other.e;
            }
            return f < other.f;
        }
    }
}
