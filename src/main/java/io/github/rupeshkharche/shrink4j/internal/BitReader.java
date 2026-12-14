package io.github.rupeshkharche.shrink4j.internal;

import io.github.rupeshkharche.shrink4j.CorruptDataException;

import java.util.Arrays;

/**
 * Reads bits from a byte array, most-significant bit first.
 *
 * <p>The constructor copies the input array; later changes to the caller's array are not visible to
 * this reader. Instances are stateful and not thread-safe.
 *
 * <p>Internal API: not part of the public compatibility surface.
 */
public final class BitReader {

    private final byte[] buffer;
    private long bitPosition;

    /**
     * Creates a reader positioned at the first bit of {@code bytes}.
     *
     * @param bytes bytes to read; must not be {@code null}
     * @throws NullPointerException if {@code bytes} is {@code null}
     */
    public BitReader(byte[] bytes) {
        bitPosition = 0L;
        buffer = Arrays.copyOf(bytes, bytes.length);
    }

    /**
     * Returns the number of unread bits.
     *
     * @return unread bits, from {@code 0} to {@code 8 * bytes.length}
     */
    public long bitsRemaining() {
        return ((long) buffer.length << 3) - bitPosition;
    }

    /**
     * Reads the next bit.
     *
     * @return {@code 0} or {@code 1}
     * @throws CorruptDataException if no bits remain
     */
    public int readBit() {
        if (bitsRemaining() < 1) {
            throw new CorruptDataException("no data left to read");
        }
        int bufferIdx = (int) (bitPosition >>> 3);
        int bitOffset = (int) (bitPosition & 7);
        bitPosition++;
        return (buffer[bufferIdx] >>> (7 - bitOffset)) & 1;
    }

    /**
     * Reads {@code count} bits, most-significant first, as an unsigned value.
     *
     * <p>When {@code count} is {@code 0}, this method returns {@code 0} without consuming input. A
     * call that fails consumes no input.
     *
     * @param count number of bits to read, from {@code 0} to {@code 64}
     * @return the bits read; for {@code count < 64} the result is non-negative
     * @throws IllegalArgumentException if {@code count} is outside {@code [0, 64]}
     * @throws CorruptDataException if fewer than {@code count} bits remain
     */
    public long readBits(int count) {
        if (count < 0 || count > 64) {
            throw new IllegalArgumentException("count must be between 0 and 64");
        }
        if (bitsRemaining() < count) {
            throw new CorruptDataException("no data left to read");
        }
        if (count == 0) {
            return 0L;
        }

        long result = 0L;
        int remaining = count;
        while (remaining > 0) {
            int bufferIdx = (int) (bitPosition >>> 3);
            int byteOffset = (int) (bitPosition & 7);
            int space = 8 - byteOffset;
            int take = Math.min(space, remaining);
            int shift = space - take;
            int chunk = (buffer[bufferIdx] >>> shift) & ((1 << take) - 1);

            result = (result << take) | chunk;
            remaining -= take;
            bitPosition += take;
        }
        return result;
    }
}
