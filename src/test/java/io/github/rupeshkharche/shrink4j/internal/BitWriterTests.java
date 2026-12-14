package io.github.rupeshkharche.shrink4j.internal;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

import java.util.Random;

public class BitWriterTests {

    @Test
    public void emptyWriterHasZeroBitsAndNoBytes() {
        BitWriter defaultWriter = new BitWriter();
        assertEquals(0L, defaultWriter.getBitCount());
        assertArrayEquals(new byte[0], defaultWriter.toByteArray());

        BitWriter zeroCapacityWriter = new BitWriter(0);
        assertEquals(0L, zeroCapacityWriter.getBitCount());
        assertArrayEquals(new byte[0], zeroCapacityWriter.toByteArray());
    }

    @Test
    public void oneBitSetsTopBitOfFirstByte() {
        BitWriter oneWriter = new BitWriter();
        oneWriter.writeBit(1);
        assertEquals(1L, oneWriter.getBitCount());
        assertArrayEquals(new byte[] {(byte) 0x80}, oneWriter.toByteArray());

        BitWriter zeroWriter = new BitWriter();
        zeroWriter.writeBit(0);
        assertEquals(1L, zeroWriter.getBitCount());
        assertArrayEquals(new byte[] {0x00}, zeroWriter.toByteArray());
    }

    @Test
    public void bitsFillBytesMostSignificantBitFirst() {
        BitWriter writer = new BitWriter();
        int[] bits = {1, 0, 1, 1, 0, 0, 1, 0};
        for (int bit : bits) {
            writer.writeBit(bit);
        }

        assertEquals(8L, writer.getBitCount());
        assertArrayEquals(new byte[] {(byte) 0xB2}, writer.toByteArray());

        writer.writeBit(1);
        assertEquals(9L, writer.getBitCount());
        assertArrayEquals(new byte[] {(byte) 0xB2, (byte) 0x80}, writer.toByteArray());
    }

    @Test
    public void writeBitsWritesLowBitsMostSignificantFirst() {
        BitWriter writer = new BitWriter();
        writer.writeBits(0b101, 3);

        assertEquals(3L, writer.getBitCount());
        assertArrayEquals(new byte[] {(byte) 0xA0}, writer.toByteArray());
    }

    @Test
    public void writeBitsWithZeroCountIsNoOp() {
        BitWriter writer = new BitWriter();
        writer.writeBit(1);
        writer.writeBits(0xFFFFL, 0);

        assertEquals(1L, writer.getBitCount());
        assertArrayEquals(new byte[] {(byte) 0x80}, writer.toByteArray());
    }

    @Test
    public void alignedWidthsAtOffsetZero() {
        assertWriteBits(0xABL, 8, new byte[] {(byte) 0xAB});
        assertWriteBits(0xABCDL, 16, new byte[] {(byte) 0xAB, (byte) 0xCD});
        assertWriteBits(
                0x89ABCDEFL, 32, new byte[] {(byte) 0x89, (byte) 0xAB, (byte) 0xCD, (byte) 0xEF});
    }

    @Test
    public void writes64BitsAtEveryByteOffset() {
        long[] values = {0xFEDC_BA98_7654_3210L, Long.MIN_VALUE, -1L};

        for (long value : values) {
            for (int offset = 0; offset < 8; offset++) {
                BitWriter writer = new BitWriter();
                Oracle oracle = new Oracle();
                writer.writeBits(0L, offset);
                oracle.writeBits(0L, offset);
                writer.writeBits(value, 64);
                oracle.writeBits(value, 64);

                String message = "value=" + value + ", offset=" + offset;
                assertEquals(offset + 64L, writer.getBitCount(), message);
                assertArrayEquals(oracle.toByteArray(), writer.toByteArray(), message);
            }
        }
    }

    @Test
    public void writeBitsIgnoresBitsAboveCount() {
        BitWriter highBitsWriter = new BitWriter();
        highBitsWriter.writeBits(0xFFFFL, 4);

        BitWriter lowBitsWriter = new BitWriter();
        lowBitsWriter.writeBits(0xFL, 4);

        assertEquals(4L, highBitsWriter.getBitCount());
        assertArrayEquals(lowBitsWriter.toByteArray(), highBitsWriter.toByteArray());
    }

    @Test
    public void rejectsInvalidArguments() {
        assertThrows(IllegalArgumentException.class, () -> new BitWriter(-1));
        assertThrows(IllegalArgumentException.class, () -> new BitWriter(Integer.MAX_VALUE));

        BitWriter writer = new BitWriter();
        assertThrows(IllegalArgumentException.class, () -> writer.writeBit(-1));
        assertThrows(IllegalArgumentException.class, () -> writer.writeBit(2));
        assertThrows(IllegalArgumentException.class, () -> writer.writeBits(0L, -1));
        assertThrows(IllegalArgumentException.class, () -> writer.writeBits(0L, 65));

        assertEquals(0L, writer.getBitCount());
        assertArrayEquals(new byte[0], writer.toByteArray());
    }

    @Test
    public void unusedBitsInLastByteAreZero() {
        BitWriter writer = new BitWriter();
        writer.writeBit(1);

        assertArrayEquals(new byte[] {(byte) 0x80}, writer.toByteArray());
    }

    @Test
    public void toByteArrayReturnsFreshCopyAndDoesNotResetWriter() {
        BitWriter writer = new BitWriter();
        writer.writeBits(0xA5L, 8);

        byte[] first = writer.toByteArray();
        byte[] second = writer.toByteArray();
        assertArrayEquals(first, second);
        assertArrayEquals(new byte[] {(byte) 0xA5}, first);

        first[0] = 0;
        assertArrayEquals(new byte[] {(byte) 0xA5}, writer.toByteArray());
        assertArrayEquals(new byte[] {(byte) 0xA5}, second);

        writer.writeBit(1);
        assertEquals(9L, writer.getBitCount());
        assertArrayEquals(new byte[] {(byte) 0xA5, (byte) 0x80}, writer.toByteArray());
    }

    @Test
    public void growsBeyondInitialCapacity() {
        BitWriter writer = new BitWriter(1);
        Oracle oracle = new Oracle();

        for (int i = 0; i < 125_000; i++) {
            int value = i & 0xFF;
            writer.writeBits(value, 8);
            oracle.writeBits(value, 8);
        }

        assertEquals(1_000_000L, writer.getBitCount());
        assertArrayEquals(oracle.toByteArray(), writer.toByteArray());
    }

    @Test
    public void randomizedWritesMatchOracle() {
        long seed = 0x5EEDL;
        Random random = new Random(seed);
        BitWriter writer = new BitWriter(0);
        Oracle oracle = new Oracle();

        for (int i = 0; i < 10_000; i++) {
            if (random.nextBoolean()) {
                int bit = random.nextInt(2);
                writer.writeBit(bit);
                oracle.writeBit(bit);
            } else {
                int count = random.nextInt(65);
                long value = random.nextLong();
                writer.writeBits(value, count);
                oracle.writeBits(value, count);
            }
        }

        String message = "seed=" + seed;
        assertEquals(oracle.bitCount(), writer.getBitCount(), message);
        assertArrayEquals(oracle.toByteArray(), writer.toByteArray(), message);
    }

    private static void assertWriteBits(long value, int count, byte[] expected) {
        BitWriter writer = new BitWriter();
        writer.writeBits(value, count);

        assertEquals(count, writer.getBitCount());
        assertArrayEquals(expected, writer.toByteArray());
    }

    private static final class Oracle {
        private final StringBuilder bits = new StringBuilder();

        void writeBit(int bit) {
            bits.append(bit == 0 ? '0' : '1');
        }

        void writeBits(long value, int count) {
            for (int i = count - 1; i >= 0; i--) {
                bits.append(((value >>> i) & 1L) == 0 ? '0' : '1');
            }
        }

        long bitCount() {
            return bits.length();
        }

        byte[] toByteArray() {
            int byteLength = (bits.length() + 7) / 8;
            byte[] bytes = new byte[byteLength];

            for (int i = 0; i < bits.length(); i++) {
                if (bits.charAt(i) == '1') {
                    bytes[i / 8] |= (byte) (1 << (7 - (i & 7)));
                }
            }

            return bytes;
        }
    }
}
