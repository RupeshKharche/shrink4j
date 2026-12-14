package io.github.rupeshkharche.shrink4j.gorilla;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.rupeshkharche.shrink4j.CorruptDataException;
import io.github.rupeshkharche.shrink4j.internal.BitReader;
import io.github.rupeshkharche.shrink4j.internal.BitWriter;
import io.github.rupeshkharche.shrink4j.internal.Format;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Random;

public class GorillaTimestampCodecTest {

    private static final GorillaTimestampCodec CODEC = new GorillaTimestampCodec();
    private static final long BASE_TIMESTAMP = 1_700_000_000_000L;
    private static final long BASE_DELTA = 1_000L;

    @Test
    public void emptyRoundTripsAndEncodesHeaderOnly() {
        byte[] encoded = CODEC.encode(new long[0]);

        assertEquals(6, encoded.length);
        assertArrayEquals(new byte[] {1, 2, 0, 0, 0, 0}, encoded);
        assertArrayEquals(new long[0], CODEC.decode(encoded));
    }

    @Test
    public void singleValueRoundTrips() {
        assertRoundTrip(0L);
        assertRoundTrip(-1L);
        assertRoundTrip(1L);
        assertRoundTrip(42L);
        assertRoundTrip(Long.MIN_VALUE);
        assertRoundTrip(Long.MAX_VALUE);

        assertEquals(14, CODEC.encode(new long[] {42L}).length);
    }

    @Test
    public void twoValuesRoundTrip() {
        assertRoundTrip(0L, 1L);
        assertRoundTrip(100L, 160L);
        assertRoundTrip(160L, 100L);
        assertRoundTrip(-5L, -10L);
        assertRoundTrip(0L, Long.MAX_VALUE);
        assertRoundTrip(Long.MIN_VALUE, 0L);
        assertRoundTrip(Long.MIN_VALUE, Long.MAX_VALUE);
        assertRoundTrip(Long.MAX_VALUE, Long.MIN_VALUE);

        assertEquals(22, CODEC.encode(new long[] {42L, 43L}).length);
    }

    @Test
    public void constantIntervalSeriesRoundTripCompactly() {
        // Deltas 60, 60, 59, 61 -> delta-of-delta 0, -1, 2.
        long[] paperCase = {1_000L, 1_060L, 1_120L, 1_179L, 1_240L};
        assertRoundTrip(paperCase);

        long[] regular = new long[1_000];
        for (int i = 0; i < regular.length; i++) {
            regular[i] = BASE_TIMESTAMP + i * 60_000L;
        }

        byte[] encoded = CODEC.encode(regular);
        assertArrayEquals(regular, CODEC.decode(encoded));
        assertTrue(
                encoded.length < 200,
                "constant interval series should be tiny but was " + encoded.length + " bytes");
    }

    @Test
    public void bucketBoundariesRoundTripAndSelectExpectedPrefix() {
        assertBucket(0L, "0");

        long[] sevenBit = {-63L, 64L};
        for (long dod : sevenBit) {
            assertBucket(dod, "10");
        }

        long[] nineBit = {-255L, -64L, 65L, 256L};
        for (long dod : nineBit) {
            assertBucket(dod, "110");
        }

        long[] twelveBit = {-2047L, -256L, 257L, 2048L};
        for (long dod : twelveBit) {
            assertBucket(dod, "1110");
        }

        long[] fallback = {-2048L, 2049L, 1L << 40, -(1L << 40), Long.MIN_VALUE, Long.MAX_VALUE};
        for (long dod : fallback) {
            assertBucket(dod, "1111");
        }
    }

    @Test
    public void nonMonotonicTimestampsRoundTrip() {
        assertRoundTrip(100L, 90L, 95L, 80L, 200L, 50L);
        assertRoundTrip(0L, -1L, -2L, -3L, -2L, -1L, 0L);
        assertRoundTrip(1_000L, 1_010L, 990L, 1_020L, 980L);
        assertRoundTrip(10L, 5L, 20L, 1L, 30L, 2L);
    }

    @Test
    public void extremeTimestampsRoundTrip() {
        assertRoundTrip(Long.MIN_VALUE, Long.MAX_VALUE, Long.MIN_VALUE, Long.MAX_VALUE);
        assertRoundTrip(Long.MAX_VALUE, Long.MAX_VALUE, Long.MAX_VALUE);
        assertRoundTrip(Long.MIN_VALUE, Long.MIN_VALUE, Long.MIN_VALUE);
        assertRoundTrip(Long.MAX_VALUE, 0L, Long.MIN_VALUE);
        assertRoundTrip(0L, Long.MIN_VALUE, Long.MAX_VALUE, 0L);
        assertRoundTrip(Long.MAX_VALUE - 1, Long.MIN_VALUE + 1, Long.MAX_VALUE - 1);
    }

    @Test
    public void structuredSeriesRoundTrip() {
        long[] allEqual = new long[500];
        Arrays.fill(allEqual, 42L);
        assertRoundTrip(allEqual, "all equal");

        long[] missingPoints = {1_000L, 1_060L, 1_180L, 1_240L, 1_480L, 1_600L};
        assertRoundTrip(missingPoints, "missing points");

        Random random = new Random(0xBEEFL);
        long[] jittered = new long[1_000];
        long current = BASE_TIMESTAMP;
        for (int i = 0; i < jittered.length; i++) {
            current += 60_000L + random.nextInt(2_001) - 1_000;
            jittered[i] = current;
        }
        assertRoundTrip(jittered, "regular with jitter");
    }

    @Test
    public void randomizedSeriesRoundTrip() {
        long seed = 0x5EEDL;
        Random random = new Random(seed);

        for (int trial = 0; trial < 300; trial++) {
            int size = random.nextInt(2_000);
            boolean jittered = random.nextBoolean();
            long[] values = new long[size];
            long current = random.nextLong();

            for (int i = 0; i < size; i++) {
                if (jittered) {
                    current += random.nextInt(2_001) - 1_000;
                    values[i] = current;
                } else {
                    values[i] = random.nextLong();
                }
            }

            String message = "seed=" + seed + ", trial=" + trial + ", size=" + size;
            assertArrayEquals(values, CODEC.decode(CODEC.encode(values)), message);
        }
    }

    @Test
    public void rejectsNullInputs() {
        assertThrows(IllegalArgumentException.class, () -> CODEC.encode(null));
        assertThrows(IllegalArgumentException.class, () -> CODEC.decode(null));
    }

    @Test
    public void rejectsWrongHeader() {
        BitWriter wrongId = new BitWriter();
        Format.writeHeader(wrongId, Format.CODEC_GORILLA_VALUE, 0);
        assertThrows(CorruptDataException.class, () -> CODEC.decode(wrongId.toByteArray()));

        assertThrows(CorruptDataException.class, () -> CODEC.decode(new byte[] {1, 0, 0, 0, 0, 0}));
        assertThrows(CorruptDataException.class, () -> CODEC.decode(new byte[] {1, 1, 0, 0, 0, 0}));
        assertThrows(CorruptDataException.class, () -> CODEC.decode(new byte[] {1, 3, 0, 0, 0, 0}));
    }

    @Test
    public void rejectsTruncatedHeader() {
        byte[] valid = {1, 2, 0, 0, 0, 0};

        for (int length = 0; length < valid.length; length++) {
            byte[] encoded = Arrays.copyOf(valid, length);
            assertThrows(
                    CorruptDataException.class, () -> CODEC.decode(encoded), "length=" + length);
        }
    }

    @Test
    public void rejectsTruncatedPayloads() {
        assertThrows(CorruptDataException.class, () -> CODEC.decode(headerOnly(1)));
        assertThrows(CorruptDataException.class, () -> CODEC.decode(headerOnly(2)));

        BitWriter missingDelta = new BitWriter();
        Format.writeHeader(missingDelta, Format.CODEC_GORILLA_TIMESTAMP, 2);
        missingDelta.writeBits(123L, 64);
        assertThrows(CorruptDataException.class, () -> CODEC.decode(missingDelta.toByteArray()));

        BitWriter partialPrefix = new BitWriter();
        Format.writeHeader(partialPrefix, Format.CODEC_GORILLA_TIMESTAMP, 3);
        partialPrefix.writeBits(1_000L, 64);
        partialPrefix.writeBits(60L, 64);
        partialPrefix.writeBits(0b111L, 3);
        assertThrows(CorruptDataException.class, () -> CODEC.decode(partialPrefix.toByteArray()));

        BitWriter truncatedFallback = new BitWriter();
        Format.writeHeader(truncatedFallback, Format.CODEC_GORILLA_TIMESTAMP, 3);
        truncatedFallback.writeBits(1_000L, 64);
        truncatedFallback.writeBits(60L, 64);
        truncatedFallback.writeBits(0b1111L, 4);
        truncatedFallback.writeBits(0xDEAD_BEEFL, 32);
        assertThrows(
                CorruptDataException.class, () -> CODEC.decode(truncatedFallback.toByteArray()));
    }

    @Test
    public void rejectsCountsLargerThanPayload() {
        BitWriter hugeCount = new BitWriter();
        Format.writeHeader(hugeCount, Format.CODEC_GORILLA_TIMESTAMP, 1_000_000);
        assertThrows(CorruptDataException.class, () -> CODEC.decode(hugeCount.toByteArray()));

        BitWriter tooFewValues = new BitWriter();
        Format.writeHeader(tooFewValues, Format.CODEC_GORILLA_TIMESTAMP, 3);
        tooFewValues.writeBits(0L, 64);
        tooFewValues.writeBits(0L, 64);
        assertThrows(CorruptDataException.class, () -> CODEC.decode(tooFewValues.toByteArray()));
    }

    @Test
    public void rejectsTrailingData() {
        byte[] empty = CODEC.encode(new long[0]);
        byte[] extraByte = Arrays.copyOf(empty, empty.length + 1);
        assertThrows(CorruptDataException.class, () -> CODEC.decode(extraByte));

        byte[] encoded = CODEC.encode(timestampsWithDod(0L));
        byte[] appendedZeroByte = Arrays.copyOf(encoded, encoded.length + 1);
        assertThrows(CorruptDataException.class, () -> CODEC.decode(appendedZeroByte));

        byte[] nonZeroPadding = encoded.clone();
        nonZeroPadding[nonZeroPadding.length - 1] |= 1;
        assertThrows(CorruptDataException.class, () -> CODEC.decode(nonZeroPadding));

        BitWriter countTooSmall = new BitWriter();
        Format.writeHeader(countTooSmall, Format.CODEC_GORILLA_TIMESTAMP, 2);
        countTooSmall.writeBits(1L, 64);
        countTooSmall.writeBits(1L, 64);
        countTooSmall.writeBit(0);
        assertThrows(CorruptDataException.class, () -> CODEC.decode(countTooSmall.toByteArray()));
    }

    private static void assertRoundTrip(long... values) {
        assertRoundTrip(values, "values=" + Arrays.toString(values));
    }

    private static void assertRoundTrip(long[] values, String message) {
        assertArrayEquals(values, CODEC.decode(CODEC.encode(values)), message);
    }

    private static void assertBucket(long dod, String expectedPrefix) {
        long[] values = timestampsWithDod(dod);
        String message = "dod=" + dod;

        assertArrayEquals(values, CODEC.decode(CODEC.encode(values)), message);
        assertEquals(expectedPrefix, dodPrefix(CODEC.encode(values)), message);
    }

    private static long[] timestampsWithDod(long dod) {
        return new long[] {
            BASE_TIMESTAMP, BASE_TIMESTAMP + BASE_DELTA, BASE_TIMESTAMP + 2 * BASE_DELTA + dod
        };
    }

    private static String dodPrefix(byte[] encoded) {
        BitReader reader = new BitReader(encoded);
        assertEquals(3, Format.readHeader(reader, Format.CODEC_GORILLA_TIMESTAMP));
        reader.readBits(64); // raw t0
        reader.readBits(64); // raw first delta

        if (reader.readBit() == 0) {
            return "0";
        }
        if (reader.readBit() == 0) {
            return "10";
        }
        if (reader.readBit() == 0) {
            return "110";
        }
        if (reader.readBit() == 0) {
            return "1110";
        }
        return "1111";
    }

    private static byte[] headerOnly(int count) {
        BitWriter writer = new BitWriter();
        Format.writeHeader(writer, Format.CODEC_GORILLA_TIMESTAMP, count);
        return writer.toByteArray();
    }
}
