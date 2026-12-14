package io.github.rupeshkharche.shrink4j;

/**
 * Encodes and decodes {@code double[]} values.
 *
 * <p>Implementations must be lossless: decoding an encoded array reproduces the exact raw 64-bit
 * pattern of every value, including NaN payloads, infinities, signed zero, and subnormals.
 * Correctness is defined by {@link Double#doubleToRawLongBits(double)}, not by {@code ==}.
 */
public interface DoubleCodec {

    /**
     * Encodes {@code values}.
     *
     * @param values values to encode; must not be {@code null}
     * @return encoded bytes, never {@code null}
     * @throws IllegalArgumentException if {@code values} is {@code null}
     */
    byte[] encode(double[] values);

    /**
     * Decodes bytes in the format written by {@link #encode(double[])}.
     *
     * @param encoded encoded bytes; must not be {@code null}
     * @return decoded values
     * @throws IllegalArgumentException if {@code encoded} is {@code null}
     * @throws CorruptDataException if {@code encoded} is malformed or truncated
     */
    double[] decode(byte[] encoded);
}
