package io.github.rupeshkharche.shrink4j.internal;

import io.github.rupeshkharche.shrink4j.CorruptDataException;

/**
 * Shared 48-bit stream header: codec id (8 bits), format version (8 bits), and value count (32
 * bits), written most-significant bit first.
 *
 * <p>Codec ids and the version are part of the encoded format and cannot change without a version
 * bump. Internal API: not part of the public compatibility surface.
 */
public final class Format {

    /** Codec id for Gorilla delta-of-delta timestamps. */
    public static final int CODEC_GORILLA_TIMESTAMP = 1;

    /** Codec id for Gorilla XOR {@code double} values. */
    public static final int CODEC_GORILLA_VALUE = 2;

    /** Codec id for ALP decimal vectors. */
    public static final int CODEC_ALP = 3;

    /** Current format version written into every header. Version 1 streams are rejected. */
    public static final int VERSION = 2;

    private static final int HEADER_BITS = 48;

    /** Prevents instantiation. */
    private Format() {}

    /**
     * Writes a header.
     *
     * @param w writer to write to; must not be {@code null}
     * @param codecId codec identifier, from {@code 0} to {@code 255}
     * @param count number of values, non-negative
     * @throws IllegalArgumentException if {@code codecId} is outside {@code [0, 255]} or {@code
     *     count} is negative
     * @throws NullPointerException if {@code w} is {@code null}
     */
    public static void writeHeader(BitWriter w, int codecId, int count) {
        if (codecId < 0 || codecId > 0xFF) {
            throw new IllegalArgumentException("codecId must be between 0 and 255");
        }
        if (count < 0) {
            throw new IllegalArgumentException("count must be greater than or equal to 0");
        }
        w.writeBits(codecId, 8);
        w.writeBits(VERSION, 8);
        w.writeBits(count, 32);
    }

    /**
     * Reads and validates a header.
     *
     * <p>When this method returns, 48 bits have been consumed.
     *
     * @param r reader to read from; must not be {@code null}
     * @param expectedCodecId codec identifier that the header must contain
     * @return value count, from {@code 0} to {@code Integer.MAX_VALUE}
     * @throws CorruptDataException if fewer than 48 bits remain, the codec id does not match {@code
     *     expectedCodecId}, the version is not {@link #VERSION}, or the count does not fit in a
     *     non-negative {@code int}
     * @throws NullPointerException if {@code r} is {@code null}
     */
    public static int readHeader(BitReader r, int expectedCodecId) {
        if (r.bitsRemaining() < HEADER_BITS) {
            throw new CorruptDataException(
                    "truncated header: expected %d bits but found %d"
                            .formatted(HEADER_BITS, r.bitsRemaining()));
        }

        long codecId = r.readBits(8);
        if (codecId != expectedCodecId) {
            throw new CorruptDataException(
                    "expected codec id %d but found %d".formatted(expectedCodecId, codecId));
        }

        long version = r.readBits(8);
        if (version != VERSION) {
            throw new CorruptDataException("unsupported version: %d".formatted(version));
        }

        long count = r.readBits(32);
        if (count > Integer.MAX_VALUE) {
            throw new CorruptDataException("value count too large: %d".formatted(count));
        }
        return (int) count;
    }
}
