package io.github.rupeshkharche.shrink4j.internal;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.github.rupeshkharche.shrink4j.CorruptDataException;

import org.junit.jupiter.api.Test;

import java.util.Arrays;

public class FormatTests {

    // Mirrors of the wire contract, deliberately not read from Format so this
    // suite fails if a constant value silently changes.
    private static final int TIMESTAMP_CODEC = 1;
    private static final int VALUE_CODEC = 2;
    private static final int ALP_CODEC = 3;
    private static final int VERSION = 2;

    @Test
    public void writeHeaderLaysOutCodecVersionAndCountBigEndian() {
        assertHeader(TIMESTAMP_CODEC, 0, new byte[] {1, VERSION, 0, 0, 0, 0});
        assertHeader(TIMESTAMP_CODEC, 1, new byte[] {1, VERSION, 0, 0, 0, 1});
        assertHeader(VALUE_CODEC, 2, new byte[] {2, VERSION, 0, 0, 0, 2});
        assertHeader(ALP_CODEC, 0x1234_5678, new byte[] {3, VERSION, 0x12, 0x34, 0x56, 0x78});
        assertHeader(
                ALP_CODEC,
                Integer.MAX_VALUE,
                new byte[] {3, VERSION, 0x7F, (byte) 0xFF, (byte) 0xFF, (byte) 0xFF});
    }

    @Test
    public void writeHeaderAcceptsBoundaryCodecIds() {
        assertHeader(0, 0, new byte[] {0, VERSION, 0, 0, 0, 0});
        assertHeader(0xFF, 0, new byte[] {(byte) 0xFF, VERSION, 0, 0, 0, 0});
    }

    @Test
    public void readHeaderRoundTripsAllCodecIdsAndCounts() {
        int[] codecIds = {TIMESTAMP_CODEC, VALUE_CODEC, ALP_CODEC};
        int[] counts = {0, 1, 2, 0x1234_5678, Integer.MAX_VALUE};

        for (int codecId : codecIds) {
            for (int count : counts) {
                BitWriter writer = new BitWriter();
                Format.writeHeader(writer, codecId, count);

                BitReader reader = new BitReader(writer.toByteArray());
                String message = "codecId=" + codecId + ", count=" + count;

                assertEquals(count, Format.readHeader(reader, codecId), message);
                assertEquals(0L, reader.bitsRemaining(), message);
            }
        }
    }

    @Test
    public void readHeaderLeavesPayloadUntouched() {
        BitWriter writer = new BitWriter();
        Format.writeHeader(writer, VALUE_CODEC, 3);
        writer.writeBits(0b10110L, 5);

        BitReader reader = new BitReader(writer.toByteArray());

        assertEquals(3, Format.readHeader(reader, VALUE_CODEC));
        assertEquals(8L, reader.bitsRemaining());
        assertEquals(0b10110L, reader.readBits(5));
        assertEquals(3L, reader.bitsRemaining());
        assertEquals(0L, reader.readBits(3));
        assertEquals(0L, reader.bitsRemaining());
    }

    @Test
    public void readHeaderRejectsWrongCodecId() {
        int[] actualIds = {0, VALUE_CODEC, 0xFF};

        for (int actualId : actualIds) {
            BitReader reader = new BitReader(new byte[] {(byte) actualId, VERSION, 0, 0, 0, 0});
            assertThrows(
                    CorruptDataException.class,
                    () -> Format.readHeader(reader, TIMESTAMP_CODEC),
                    "codecId=" + actualId);
        }
    }

    @Test
    public void readHeaderRejectsUnsupportedVersion() {
        int[] versions = {0, 1, 3, 0xFF};

        for (int version : versions) {
            BitReader reader =
                    new BitReader(new byte[] {TIMESTAMP_CODEC, (byte) version, 0, 0, 0, 0});
            assertThrows(
                    CorruptDataException.class,
                    () -> Format.readHeader(reader, TIMESTAMP_CODEC),
                    "version=" + version);
        }
    }

    @Test
    public void readHeaderRejectsTruncatedHeaderWithoutConsuming() {
        byte[] valid = {TIMESTAMP_CODEC, VERSION, 0x12, 0x34, 0x56, 0x78};

        for (int length = 0; length < valid.length; length++) {
            BitReader reader = new BitReader(Arrays.copyOf(valid, length));

            assertThrows(
                    CorruptDataException.class,
                    () -> Format.readHeader(reader, TIMESTAMP_CODEC),
                    "length=" + length);
            assertEquals(length * 8L, reader.bitsRemaining(), "length=" + length);
        }
    }

    @Test
    public void readHeaderRejectsCountAboveIntRange() {
        int[] counts = {0x8000_0000, 0xFFFF_FFFF};

        for (int count : counts) {
            byte[] bytes = {
                TIMESTAMP_CODEC,
                VERSION,
                (byte) (count >>> 24),
                (byte) (count >>> 16),
                (byte) (count >>> 8),
                (byte) count
            };
            BitReader reader = new BitReader(bytes);

            assertThrows(
                    CorruptDataException.class,
                    () -> Format.readHeader(reader, TIMESTAMP_CODEC),
                    "count=" + Integer.toUnsignedString(count));
        }
    }

    @Test
    public void writeHeaderRejectsInvalidArguments() {
        BitWriter writer = new BitWriter();

        assertThrows(IllegalArgumentException.class, () -> Format.writeHeader(writer, -1, 0));
        assertThrows(IllegalArgumentException.class, () -> Format.writeHeader(writer, 0x100, 0));
        assertThrows(
                IllegalArgumentException.class,
                () -> Format.writeHeader(writer, TIMESTAMP_CODEC, -1));
        assertThrows(
                IllegalArgumentException.class,
                () -> Format.writeHeader(writer, TIMESTAMP_CODEC, Integer.MIN_VALUE));

        assertEquals(0L, writer.getBitCount());
        assertArrayEquals(new byte[0], writer.toByteArray());
    }

    private static void assertHeader(int codecId, int count, byte[] expected) {
        BitWriter writer = new BitWriter();
        Format.writeHeader(writer, codecId, count);

        String message = "codecId=" + codecId + ", count=" + count;
        assertEquals(48L, writer.getBitCount(), message);
        assertArrayEquals(expected, writer.toByteArray(), message);
    }
}
