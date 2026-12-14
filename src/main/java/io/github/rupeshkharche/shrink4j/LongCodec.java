package io.github.rupeshkharche.shrink4j;

/**
 * Encodes and decodes {@code long[]} values.
 *
 * <p>Implementations must be lossless: every 64-bit value is preserved exactly on a round trip.
 */
public interface LongCodec {

    /**
     * Encodes {@code values}.
     *
     * @param values values to encode; must not be {@code null}
     * @return encoded bytes, never {@code null}
     * @throws IllegalArgumentException if {@code values} is {@code null}
     */
    byte[] encode(long[] values);

    /**
     * Decodes bytes in the format written by {@link #encode(long[])}.
     *
     * @param encoded encoded bytes; must not be {@code null}
     * @return decoded values
     * @throws IllegalArgumentException if {@code encoded} is {@code null}
     * @throws CorruptDataException if {@code encoded} is malformed or truncated
     */
    long[] decode(byte[] encoded);
}
