package io.github.rupeshkharche.shrink4j.internal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.github.rupeshkharche.shrink4j.CorruptDataException;

import org.junit.jupiter.api.Test;

import java.util.Random;

public class BitReaderTests {

    @Test
    public void emptyReaderHasNoData() {
        BitReader reader = new BitReader(new byte[0]);

        assertEquals(0L, reader.bitsRemaining());
        assertEquals(0L, reader.readBits(0));
        assertThrows(CorruptDataException.class, reader::readBit);
        assertThrows(CorruptDataException.class, () -> reader.readBits(1));
        assertEquals(0L, reader.bitsRemaining());
    }

    @Test
    public void zeroCountReadDoesNotAdvance() {
        BitReader reader = new BitReader(new byte[] {(byte) 0xA5});

        assertEquals(0L, reader.readBits(0));
        assertEquals(8L, reader.bitsRemaining());
        assertEquals(0xA5L, reader.readBits(8));
        assertEquals(0L, reader.bitsRemaining());
        assertEquals(0L, reader.readBits(0));
    }

    @Test
    public void rejectsInvalidCountsWithoutAdvancing() {
        BitReader reader = new BitReader(new byte[] {0x12, 0x34});

        assertThrows(IllegalArgumentException.class, () -> reader.readBits(-1));
        assertThrows(IllegalArgumentException.class, () -> reader.readBits(65));
        assertThrows(IllegalArgumentException.class, () -> reader.readBits(Integer.MIN_VALUE));
        assertThrows(IllegalArgumentException.class, () -> reader.readBits(Integer.MAX_VALUE));

        assertEquals(16L, reader.bitsRemaining());
        assertEquals(0x1234L, reader.readBits(16));
    }

    @Test
    public void readBitReturnsMostSignificantBitFirst() {
        BitReader reader = new BitReader(new byte[] {(byte) 0xB2, (byte) 0x80});
        int[] expected = {1, 0, 1, 1, 0, 0, 1, 0, 1};

        for (int i = 0; i < expected.length; i++) {
            assertEquals(expected[i], reader.readBit(), "bit " + i);
        }
        assertEquals(7L, reader.bitsRemaining());
    }

    @Test
    public void readBitStopsAtEndOfData() {
        BitReader reader = new BitReader(new byte[] {(byte) 0xFF});

        for (int i = 0; i < 8; i++) {
            assertEquals(1, reader.readBit(), "bit " + i);
        }

        assertEquals(0L, reader.bitsRemaining());
        assertThrows(CorruptDataException.class, reader::readBit);
        assertThrows(CorruptDataException.class, () -> reader.readBits(1));
        assertEquals(0L, reader.bitsRemaining());
    }

    @Test
    public void readBitsReturnsUnsignedValues() {
        assertEquals(0xFFL, new BitReader(new byte[] {(byte) 0xFF}).readBits(8));
        assertEquals(0x80L, new BitReader(new byte[] {(byte) 0x80}).readBits(8));
        assertEquals(0xABL, new BitReader(new byte[] {(byte) 0xAB}).readBits(8));
        assertEquals(0xCDL, new BitReader(new byte[] {(byte) 0xCD}).readBits(8));
        assertEquals(0xABCDL, new BitReader(new byte[] {(byte) 0xAB, (byte) 0xCD}).readBits(16));
        assertEquals(
                0x89ABCDEFL,
                new BitReader(new byte[] {(byte) 0x89, (byte) 0xAB, (byte) 0xCD, (byte) 0xEF})
                        .readBits(32));
        assertEquals(
                Long.MIN_VALUE,
                new BitReader(new byte[] {(byte) 0x80, 0, 0, 0, 0, 0, 0, 0}).readBits(64));
    }

    @Test
    public void readsAlignedWidths() {
        BitReader reader = new BitReader(new byte[] {(byte) 0xAB, (byte) 0xCD, (byte) 0xEF, 0x01});

        assertEquals(0xABL, reader.readBits(8));
        assertEquals(0xCDEFL, reader.readBits(16));
        assertEquals(0x01L, reader.readBits(8));
        assertEquals(0L, reader.bitsRemaining());
    }

    @Test
    public void reads64BitsAtEveryByteOffset() {
        long[] values = {0xFEDC_BA98_7654_3210L, Long.MIN_VALUE, -1L, 0x00FF_00FF_00FF_00FFL};

        for (long value : values) {
            for (int offset = 0; offset < 8; offset++) {
                Oracle oracle = new Oracle();
                oracle.writeBits((1L << offset) - 1, offset);
                oracle.writeBits(value, 64);

                byte[] bytes = oracle.toByteArray();
                BitReader reader = new BitReader(bytes);
                String message = "value=" + Long.toHexString(value) + ", offset=" + offset;

                assertEquals((1L << offset) - 1, reader.readBits(offset), message);
                assertEquals(value, reader.readBits(64), message);
                assertEquals(bytes.length * 8L - offset - 64L, reader.bitsRemaining(), message);
            }
        }
    }

    @Test
    public void readsUnalignedSpansAcrossByteBoundaries() {
        Oracle oracle = new Oracle();
        oracle.writeBits(0b1101L, 4);
        oracle.writeBits(0b001011L, 6);
        oracle.writeBits(0xABCL, 12);
        oracle.writeBit(1);
        oracle.writeBits(0L, 9);
        byte[] bytes = oracle.toByteArray();

        BitReader single = new BitReader(bytes);
        assertEquals(0b1101L, single.readBits(4));
        assertEquals(0b001011L, single.readBits(6));
        assertEquals(0xABCL, single.readBits(12));
        assertEquals(1L, single.readBits(1));
        assertEquals(0L, single.readBits(9));
        assertEquals(0L, single.bitsRemaining());

        BitReader split = new BitReader(bytes);
        assertEquals(0b1101L, split.readBits(4));
        assertEquals(0b001011L, split.readBits(6));
        assertEquals(0b101L, split.readBits(3));
        assertEquals(0b010111100L, split.readBits(9));
        assertEquals(1L, split.readBits(1));
        assertEquals(0L, split.readBits(9));
        assertEquals(0L, split.bitsRemaining());
    }

    @Test
    public void readsSingleBitsAtByteEdges() {
        BitReader reader = new BitReader(new byte[] {0x01, 0x7F});

        assertEquals(0L, reader.readBits(7));
        assertEquals(1L, reader.readBits(1));
        assertEquals(0L, reader.readBits(1));
        assertEquals(0x7FL, reader.readBits(7));
        assertEquals(0L, reader.bitsRemaining());
    }

    @Test
    public void sequentialReadsConsumeAllBits() {
        int[] widths = {1, 7, 9, 17, 23, 5, 2};
        Random random = new Random(0xBEEFL);
        Oracle oracle = new Oracle();
        long[] written = new long[widths.length];

        for (int i = 0; i < widths.length; i++) {
            written[i] = random.nextLong() & mask(widths[i]);
            oracle.writeBits(written[i], widths[i]);
        }

        BitReader reader = new BitReader(oracle.toByteArray());
        for (int i = 0; i < widths.length; i++) {
            assertEquals(written[i], reader.readBits(widths[i]), "width " + widths[i]);
        }

        assertEquals(0L, reader.bitsRemaining());
        assertThrows(CorruptDataException.class, () -> reader.readBits(1));
    }

    @Test
    public void overReadThrowsWithoutAdvancing() {
        BitReader reader = new BitReader(new byte[] {(byte) 0xDE, (byte) 0xAD});

        assertEquals(0xDL, reader.readBits(4));
        assertEquals(12L, reader.bitsRemaining());

        assertThrows(CorruptDataException.class, () -> reader.readBits(13));
        assertEquals(12L, reader.bitsRemaining());

        assertEquals(0xEADL, reader.readBits(12));
        assertEquals(0L, reader.bitsRemaining());
        assertThrows(CorruptDataException.class, reader::readBit);
        assertThrows(CorruptDataException.class, () -> reader.readBits(64));
    }

    @Test
    public void constructorCopiesInputBytes() {
        byte[] bytes = {0x5A, (byte) 0xC3};
        BitReader reader = new BitReader(bytes);

        bytes[0] = 0;
        bytes[1] = 0;

        assertEquals(0x5AC3L, reader.readBits(16));
    }

    @Test
    public void randomizedReadsMatchOracle() {
        long seed = 0x5EEDL;
        Random random = new Random(seed);
        int totalBits = 8 * (1 + random.nextInt(2_500));

        Oracle oracle = new Oracle();
        for (int i = 0; i < totalBits; i++) {
            oracle.writeBit(random.nextInt(2));
        }

        BitReader reader = new BitReader(oracle.toByteArray());
        int position = 0;
        while (position < totalBits) {
            int remaining = totalBits - position;
            String message = "seed=" + seed + ", position=" + position;

            if (random.nextBoolean()) {
                assertEquals(oracle.readBits(position, 1), reader.readBit(), message);
                position++;
            } else {
                int count = 1 + random.nextInt(Math.min(64, remaining));
                assertEquals(oracle.readBits(position, count), reader.readBits(count), message);
                position += count;
            }

            assertEquals(totalBits - position, reader.bitsRemaining(), message);
        }

        assertEquals(0L, reader.bitsRemaining());
        assertThrows(CorruptDataException.class, reader::readBit);
    }

    private static long mask(int bits) {
        return bits == 64 ? -1L : (1L << bits) - 1;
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

        long readBits(int offset, int count) {
            long result = 0L;
            for (int i = 0; i < count; i++) {
                result = (result << 1) | (bits.charAt(offset + i) == '1' ? 1L : 0L);
            }
            return result;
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
