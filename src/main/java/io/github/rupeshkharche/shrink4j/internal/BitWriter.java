package io.github.rupeshkharche.shrink4j.internal;

import java.util.Arrays;

/**
 * Writes bits into a growable byte array, most-significant bit first.
 *
 * <p>Unwritten bits in the final partial byte are zero. Instances are stateful and not thread-safe.
 *
 * <p>Internal API: not part of the public compatibility surface.
 */
public final class BitWriter {

    private static final int MAX_ARRAY_SIZE_BYTES = Integer.MAX_VALUE - 8;
    private static final int DEFAULT_INITIAL_CAPACITY_BYTES = 16;

    private byte[] buffer;
    private long bitCount;

    /** Creates a writer with a 16-byte initial buffer. */
    public BitWriter() {
        bitCount = 0L;
        buffer = new byte[DEFAULT_INITIAL_CAPACITY_BYTES];
    }

    /**
     * Creates a writer with the given initial buffer capacity.
     *
     * @param initialCapacityBytes initial capacity in bytes, from {@code 0} to {@code
     *     Integer.MAX_VALUE - 8}
     * @throws IllegalArgumentException if {@code initialCapacityBytes} is outside that range
     */
    public BitWriter(int initialCapacityBytes) {
        if (initialCapacityBytes > MAX_ARRAY_SIZE_BYTES) {
            throw new IllegalArgumentException(
                    "capacity must be less than %d bytes".formatted(MAX_ARRAY_SIZE_BYTES));
        }
        if (initialCapacityBytes < 0) {
            throw new IllegalArgumentException("capacity must be greater than or equal to 0");
        }
        bitCount = 0L;
        buffer = new byte[initialCapacityBytes];
    }

    /**
     * Returns the number of bits written so far.
     *
     * @return bit count, non-negative
     */
    public long getBitCount() {
        return bitCount;
    }

    /**
     * Writes one bit.
     *
     * <p>If this method throws, no bit is appended.
     *
     * @param bit {@code 0} or {@code 1}
     * @throws IllegalArgumentException if {@code bit} is neither {@code 0} nor {@code 1}
     * @throws IllegalStateException if the buffer cannot grow enough to hold the bit
     */
    public void writeBit(int bit) {
        if (bit != 0 && bit != 1) {
            throw new IllegalArgumentException("only 0 or 1 can be written");
        }

        if (resizeNeeded()) {
            resizeBuffer();
        }

        int bufferIdx = (int) (bitCount >>> 3);
        int bitOffset = (int) (bitCount & 7);
        int bitPos = 7 - bitOffset;
        if (bit == 0) {
            buffer[bufferIdx] = (byte) (buffer[bufferIdx] & ~(1 << bitPos));
        } else {
            buffer[bufferIdx] = (byte) (buffer[bufferIdx] | (1 << bitPos));
        }
        bitCount++;
    }

    /**
     * Writes the low {@code countBits} bits of {@code value}, most-significant first.
     *
     * <p>For example, {@code writeBits(0b101L, 3)} writes {@code 101}. When {@code countBits} is
     * {@code 0}, nothing is written. If this method throws, no bit is appended.
     *
     * @param value value whose low bits are written
     * @param countBits number of low bits to write, from {@code 0} to {@code 64}
     * @throws IllegalArgumentException if {@code countBits} is outside {@code [0, 64]}
     * @throws IllegalStateException if the buffer cannot grow enough to hold the bits
     */
    public void writeBits(long value, int countBits) {
        if (countBits < 0 || countBits > 64) {
            throw new IllegalArgumentException("countBits must be between 0 to 64");
        }
        ensureCapacity(countBits);

        int remaining = countBits;
        int offset, space, valueShift, byteShift, take, chunk;
        int bufferIdx;
        while (remaining > 0) {
            offset = (int) (bitCount & 7); // Current position in the current byte
            space = 8 - offset; // Free bits in the current byte
            take = Math.min(space, remaining); // Write at most 1 byte
            valueShift = remaining - take; // Start bit of this chunk in value
            chunk = (int) ((value >>> valueShift) & ((1L << take) - 1));

            byteShift = space - take;
            bufferIdx = (int) (bitCount >>> 3);
            buffer[bufferIdx] |= (byte) (chunk << byteShift);

            bitCount += take;
            remaining -= take;
        }
    }

    /**
     * Returns the written bits as a new byte array, zero-padding the final byte.
     *
     * <p>The returned array is independent of this writer and has length equal to the bit count
     * rounded up to whole bytes. This writer is unchanged.
     *
     * @return written bytes, possibly empty
     */
    public byte[] toByteArray() {
        int length = (int) ((bitCount + 7) >>> 3);
        return Arrays.copyOf(buffer, length);
    }

    /** Returns whether the buffer needs to grow to hold another bit. */
    private boolean resizeNeeded() {
        return (buffer.length * 8L) - bitCount < 1;
    }

    /** Doubles the buffer capacity; an empty buffer grows to 2 bytes. */
    private void resizeBuffer() {
        long newCapacity = (buffer.length == 0 ? 1 : buffer.length) * 2L;
        if (newCapacity > MAX_ARRAY_SIZE_BYTES) {
            throw new IllegalStateException("maximum buffer size reached");
        }
        buffer = Arrays.copyOf(buffer, (int) newCapacity);
    }

    /**
     * Ensures the buffer can hold {@code requiredBits} additional bits.
     *
     * @throws IllegalStateException if the buffer cannot grow enough to hold the bits
     */
    private void ensureCapacity(long requiredBits) {
        long newCapacity = bitCount + requiredBits;
        if (newCapacity > (MAX_ARRAY_SIZE_BYTES * 8L)) {
            throw new IllegalStateException("maximum buffer size reached");
        }
        while (buffer.length * 8L < newCapacity) {
            resizeBuffer();
        }
    }
}
