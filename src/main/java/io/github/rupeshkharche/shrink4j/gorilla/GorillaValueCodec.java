package io.github.rupeshkharche.shrink4j.gorilla;

import io.github.rupeshkharche.shrink4j.CorruptDataException;
import io.github.rupeshkharche.shrink4j.DoubleCodec;
import io.github.rupeshkharche.shrink4j.internal.BitReader;
import io.github.rupeshkharche.shrink4j.internal.BitWriter;
import io.github.rupeshkharche.shrink4j.internal.Format;

/**
 * Lossless Gorilla XOR codec for {@code double} values (Gorilla paper, §4.1.2).
 *
 * <p>Each stream starts with the shared {@link Format} header. For a non-empty stream, the first
 * value follows as raw 64 bits. Each later value is XORed with its predecessor: a zero XOR is a
 * single {@code 0} bit; a nonzero XOR starts with {@code 1}, followed by {@code 0} and the previous
 * window's payload, or by {@code 1}, a 5-bit leading-zero count, a 6-bit meaningful-bit count, and
 * the payload. A meaningful-bit count of zero represents 64; leading zeros are capped at 31, and
 * only a new-window encoding replaces the remembered window.
 *
 * <p>Raw-bit handling preserves NaN payloads, infinities, signed zero, and subnormals.
 *
 * <p>The XOR value-bit layout matches the reference {@code dgryski/go-tsz} encoding, including the
 * convention that a meaningful-bit count of zero means 64. Complete streams are not
 * byte-compatible: shrink4j uses a shared 48-bit header and stores values without interleaved
 * timestamps.
 *
 * <p>Instances are stateless and safe for concurrent use.
 *
 * @see <a href="https://www.vldb.org/pvldb/vol8/p1816-teller.pdf">Gorilla: A Fast, Scalable,
 *     In-Memory Time Series Database</a>
 */
public final class GorillaValueCodec implements DoubleCodec {

    private static final int CODEC_ID = Format.CODEC_GORILLA_VALUE;

    /** Creates a stateless codec instance. */
    public GorillaValueCodec() {}

    /**
     * Encodes {@code values} losslessly.
     *
     * @param values values to encode; must not be {@code null}
     * @return encoded bytes, never {@code null}
     * @throws IllegalArgumentException if {@code values} is {@code null}
     * @throws IllegalStateException if the output buffer cannot grow enough to hold the result
     */
    @Override
    public byte[] encode(double[] values) {
        if (values == null) {
            throw new IllegalArgumentException("values must not be null");
        }

        BitWriter writer = new BitWriter();
        Format.writeHeader(writer, CODEC_ID, values.length);

        if (values.length == 0) {
            return writer.toByteArray();
        }

        long prevValue = Double.doubleToRawLongBits(values[0]);
        writer.writeBits(prevValue, 64);
        if (values.length == 1) {
            return writer.toByteArray();
        }

        boolean hasWindow = false;
        int prevLeading = 0;
        int prevTrailing = 0;
        int prevLength = 0;
        for (int i = 1; i < values.length; i++) {
            long current = Double.doubleToRawLongBits(values[i]);
            long xor = prevValue ^ current;

            if (xor == 0) {
                writer.writeBit(0);
            } else {
                writer.writeBit(1);

                int leading = countLeadingZeroes(xor);
                int trailing = countTrailingZeroes(xor);

                if (hasWindow && leading >= prevLeading && trailing >= prevTrailing) {
                    writer.writeBit(0);
                    writer.writeBits(xor >>> prevTrailing, prevLength);
                } else {
                    writer.writeBit(1);
                    prevLeading = Math.min(leading, 31);
                    prevTrailing = trailing;
                    prevLength = 64 - prevLeading - prevTrailing;

                    writer.writeBits(prevLeading, 5);
                    writer.writeBits(prevLength == 64 ? 0 : prevLength, 6);
                    writer.writeBits(xor >>> prevTrailing, prevLength);

                    hasWindow = true;
                }
            }

            prevValue = current;
        }
        return writer.toByteArray();
    }

    /**
     * Decodes a stream written by {@link #encode(double[])}.
     *
     * @param encoded encoded bytes; must not be {@code null}
     * @return decoded values; the length equals the header count
     * @throws IllegalArgumentException if {@code encoded} is {@code null}
     * @throws CorruptDataException if the header is invalid, the payload is truncated, a window is
     *     invalid or reused before it is defined, or trailing data or non-zero padding is present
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

        long minPayloadBits = 64L + (count - 1L);
        if (reader.bitsRemaining() < minPayloadBits) {
            throw new CorruptDataException(
                    "value count %d exceeds remaining data (%d bits)"
                            .formatted(count, reader.bitsRemaining()));
        }

        double[] values = new double[count];
        long prevBits = reader.readBits(64);
        values[0] = Double.longBitsToDouble(prevBits);

        boolean hasWindow = false;
        int prevLeading = 0;
        int prevTrailing = 0;
        int prevLength = 0;

        for (int i = 1; i < count; i++) {
            long currentBits;
            if (reader.readBit() == 0) {
                currentBits = prevBits;
            } else {
                long xor;
                if (reader.readBit() == 0) {
                    if (!hasWindow) {
                        throw new CorruptDataException("reuse before any window was defined");
                    }
                    xor = reader.readBits(prevLength) << prevTrailing;
                } else {
                    prevLeading = (int) reader.readBits(5);
                    int windowLength = (int) reader.readBits(6);
                    prevLength = windowLength == 0 ? 64 : windowLength;
                    if (prevLeading + prevLength > 64) {
                        throw new CorruptDataException(
                                "invalid window: leading zeros %d + length %d > 64"
                                        .formatted(prevLeading, prevLength));
                    }
                    prevTrailing = 64 - prevLeading - prevLength;
                    xor = reader.readBits(prevLength) << prevTrailing;
                    hasWindow = true;
                }
                currentBits = prevBits ^ xor;
            }

            values[i] = Double.longBitsToDouble(currentBits);
            prevBits = currentBits;
        }

        requireFullyConsumed(reader);
        return values;
    }

    /** Returns the number of leading zero bits in {@code value}. */
    private static int countLeadingZeroes(long value) {
        return Long.numberOfLeadingZeros(value);
    }

    /** Returns the number of trailing zero bits in {@code value}. */
    private static int countTrailingZeroes(long value) {
        return Long.numberOfTrailingZeros(value);
    }

    /** Rejects trailing bytes and non-zero padding bits. */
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
}
