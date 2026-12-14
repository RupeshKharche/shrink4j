package io.github.rupeshkharche.shrink4j.gorilla;

import io.github.rupeshkharche.shrink4j.CorruptDataException;
import io.github.rupeshkharche.shrink4j.LongCodec;
import io.github.rupeshkharche.shrink4j.internal.BitReader;
import io.github.rupeshkharche.shrink4j.internal.BitWriter;
import io.github.rupeshkharche.shrink4j.internal.Format;

/**
 * Lossless Gorilla delta-of-delta codec for 64-bit timestamps (Gorilla paper, §4.1.1).
 *
 * <p>Each stream starts with the shared {@link Format} header. For a non-empty stream, the first
 * timestamp follows as raw 64 bits; with at least two values, the first delta also follows as raw
 * 64 bits. Each later value stores the delta of deltas: {@code 0} for zero; {@code 10} plus 7
 * biased bits for {@code [-63, 64]}; {@code 110} plus 9 biased bits for {@code [-255, 256]}; {@code
 * 1110} plus 12 biased bits for {@code [-2047, 2048]}; and otherwise {@code 1111} plus a raw 64-bit
 * value. The biases are 63, 255, and 2047.
 *
 * <p>This format differs from the paper: the first delta and the fallback delta-of-delta are
 * written as raw 64-bit values instead of fixed-width fields. It is therefore not byte-compatible
 * with implementations that follow the paper's encoding. Deltas use two's-complement wraparound, so
 * every {@code long} sequence round-trips exactly.
 *
 * <p>Instances are stateless and safe for concurrent use.
 *
 * @see <a href="https://www.vldb.org/pvldb/vol8/p1816-teller.pdf">Gorilla: A Fast, Scalable,
 *     In-Memory Time Series Database</a>
 */
public final class GorillaTimestampCodec implements LongCodec {

    private static final int CODEC_ID = Format.CODEC_GORILLA_TIMESTAMP;

    /** Creates a stateless codec instance. */
    public GorillaTimestampCodec() {}

    /**
     * Encodes {@code values} losslessly.
     *
     * @param values timestamps to encode; must not be {@code null}
     * @return encoded bytes, never {@code null}
     * @throws IllegalArgumentException if {@code values} is {@code null}
     * @throws IllegalStateException if the output buffer cannot grow enough to hold the result
     */
    @Override
    public byte[] encode(long[] values) {
        if (values == null) {
            throw new IllegalArgumentException("values must not be null");
        }

        BitWriter writer = new BitWriter();
        Format.writeHeader(writer, CODEC_ID, values.length);

        if (values.length == 0) {
            return writer.toByteArray();
        }

        writer.writeBits(values[0], 64);
        if (values.length == 1) {
            return writer.toByteArray();
        }

        long delta = values[1] - values[0];
        writer.writeBits(delta, 64);

        long prevDelta = delta;
        for (int i = 2; i < values.length; i++) {
            delta = values[i] - values[i - 1];
            long dod = delta - prevDelta;
            writeDeltaOfDelta(writer, dod);
            prevDelta = delta;
        }

        return writer.toByteArray();
    }

    /**
     * Decodes a stream written by {@link #encode(long[])}.
     *
     * @param encoded encoded bytes; must not be {@code null}
     * @return decoded timestamps; the length equals the header count
     * @throws IllegalArgumentException if {@code encoded} is {@code null}
     * @throws CorruptDataException if the header is invalid, the payload is truncated, or trailing
     *     data or non-zero padding is present
     */
    @Override
    public long[] decode(byte[] encoded) {
        if (encoded == null) {
            throw new IllegalArgumentException("encoded must not be null");
        }

        BitReader reader = new BitReader(encoded);
        int count = Format.readHeader(reader, CODEC_ID);

        if (count == 0) {
            requireFullyConsumed(reader);
            return new long[0];
        }

        long minPayloadBits = count == 1 ? 64L : (long) count + 126L;
        if (reader.bitsRemaining() < minPayloadBits) {
            throw new CorruptDataException(
                    "value count %d exceeds remaining data (%d bits)"
                            .formatted(count, reader.bitsRemaining()));
        }

        long[] values = new long[count];
        values[0] = reader.readBits(64);
        if (count == 1) {
            requireFullyConsumed(reader);
            return values;
        }

        long delta = reader.readBits(64);
        values[1] = values[0] + delta;

        long prevDelta = delta;
        for (int i = 2; i < count; i++) {
            long dod = readDeltaOfDelta(reader);
            delta = prevDelta + dod;
            values[i] = values[i - 1] + delta;
            prevDelta = delta;
        }

        requireFullyConsumed(reader);
        return values;
    }

    /** Writes {@code dod} using the smallest applicable prefix code. */
    private void writeDeltaOfDelta(BitWriter writer, long dod) {
        if (dod == 0) {
            writer.writeBit(0);
        } else if (dod >= -63 && dod <= 64) {
            writer.writeBits(0b10L, 2);
            writer.writeBits(dod + 63, 7);
        } else if (dod >= -255 && dod <= 256) {
            writer.writeBits(0b110L, 3);
            writer.writeBits(dod + 255, 9);
        } else if (dod >= -2047 && dod <= 2048) {
            writer.writeBits(0b1110L, 4);
            writer.writeBits(dod + 2047, 12);
        } else {
            writer.writeBits(0b1111L, 4);
            writer.writeBits(dod, 64);
        }
    }

    /** Reads one delta of deltas. */
    private static long readDeltaOfDelta(BitReader reader) {
        if (reader.readBit() == 0) { // 0
            return 0L;
        }
        if (reader.readBit() == 0) { // 10
            return reader.readBits(7) - 63;
        }
        if (reader.readBit() == 0) { // 110
            return reader.readBits(9) - 255;
        }
        if (reader.readBit() == 0) { // 1110
            return reader.readBits(12) - 2047;
        }
        return reader.readBits(64); // 1111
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
