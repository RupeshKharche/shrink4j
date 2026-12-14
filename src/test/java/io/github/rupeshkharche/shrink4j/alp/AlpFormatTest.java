package io.github.rupeshkharche.shrink4j.alp;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

/**
 * Verifies the ALP wire format with an independent parser. The production decoder is not used, so
 * encoder metadata and packed values are checked directly.
 */
public class AlpFormatTest {

    private static final AlpCodec CODEC = new AlpCodec();
    private static final int VECTOR_SIZE = 1024;
    private static final double NEGATIVE_EDGE = -9223372036854774784.0;
    private static final double POSITIVE_EDGE = 9223372036854774784.0;

    @Test
    public void emptyStreamHasHeaderOnly() {
        Parsed parsed = parse(CODEC.encode(new double[0]));

        assertEquals(0, parsed.count());
        assertTrue(parsed.vectors().isEmpty());
    }

    @Test
    public void zeroVectorUsesZeroMetadata() {
        ParsedVector vector = singleVector(CODEC.encode(new double[] {0.0}), 1);

        assertEquals(0, vector.e());
        assertEquals(0, vector.f());
        assertEquals(0, vector.exceptionCount());
        assertEquals(0, vector.base());
        assertEquals(0, vector.width());
        assertArrayEquals(new long[] {0L}, vector.encoded());
    }

    @Test
    public void integersUseIntegerScalingAndForPacking() {
        ParsedVector vector = singleVector(CODEC.encode(new double[] {1.0, 2.0, 8.0}), 3);

        assertEquals(0, vector.e());
        assertEquals(0, vector.f());
        assertEquals(0, vector.exceptionCount());
        assertEquals(1, vector.base());
        assertEquals(3, vector.width());
        assertArrayEquals(new long[] {1L, 2L, 8L}, vector.encoded());
    }

    @Test
    public void goldenIntegersFreezeHeaderAndVectorBits() {
        // Independently assembled from the documented layout: 6-byte header, e=0, f=0,
        // 0 exceptions, base=1, width=3, deltas 0/1/7, then zero padding.
        byte[] expected = {
            0x03, 0x02, 0x00, 0x00, 0x00, 0x03, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00,
            0x00, 0x00, 0x08, 0x30, 0x78
        };
        double[] values = {1.0, 2.0, 8.0};

        assertArrayEquals(expected, CODEC.encode(values));
        assertBitExact(values, CODEC.decode(expected));
    }

    @Test
    public void goldenExceptionFreezesPositionAndRawBits() {
        // e=0, f=0, 1 exception, base=1, width=0, exception position 1, raw -0.0 bits.
        byte[] expected = {
            0x03, 0x02, 0x00, 0x00, 0x00, 0x02, 0x00, 0x00, 0x08, 0x00,
            0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x08, 0x00, 0x06, 0x00,
            0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00
        };
        double[] values = {1.0, -0.0};

        assertArrayEquals(expected, CODEC.encode(values));
        assertBitExact(values, CODEC.decode(expected));
    }

    @Test
    public void adjacentIntegersUseSingleBitWidth() {
        ParsedVector vector = singleVector(CODEC.encode(new double[] {1.0, 2.0}), 2);

        assertEquals(0, vector.e());
        assertEquals(0, vector.f());
        assertEquals(0, vector.exceptionCount());
        assertEquals(1, vector.base());
        assertEquals(1, vector.width());
        assertArrayEquals(new long[] {1L, 2L}, vector.encoded());
    }

    @Test
    public void constantDecimalCompressesToZeroWidth() {
        double[] values = new double[VECTOR_SIZE];
        Arrays.fill(values, 123.45);

        ParsedVector vector = singleVector(CODEC.encode(values), VECTOR_SIZE);

        assertEquals(2, vector.e());
        assertEquals(0, vector.f());
        assertEquals(0, vector.exceptionCount());
        assertEquals(12345, vector.base());
        assertEquals(0, vector.width());
        for (long encoded : vector.encoded()) {
            assertEquals(12345, encoded);
        }
    }

    @Test
    public void extremeRangeUsesFullWidth() {
        ParsedVector vector =
                singleVector(CODEC.encode(new double[] {NEGATIVE_EDGE, POSITIVE_EDGE}), 2);

        assertEquals(0, vector.e());
        assertEquals(0, vector.f());
        assertEquals(0, vector.exceptionCount());
        assertEquals(-9223372036854774784L, vector.base());
        assertEquals(64, vector.width());
        assertEquals(-9223372036854774784L, vector.encoded()[0]);
        assertEquals(9223372036854774784L, vector.encoded()[1]);
    }

    @Test
    public void negativeZeroIsStoredAsFirstPlaceholderException() {
        ParsedVector vector = singleVector(CODEC.encode(new double[] {-0.0, 1.0}), 2);

        assertEquals(0, vector.e());
        assertEquals(0, vector.f());
        assertEquals(1, vector.exceptionCount());
        assertEquals(1, vector.base());
        assertEquals(0, vector.width());
        assertArrayEquals(new int[] {0}, vector.positions());
        assertArrayEquals(new long[] {0x8000000000000000L}, vector.rawValues());
    }

    @Test
    public void singleExceptionValueUsesZeroPlaceholder() {
        assertSingleException(-0.0, 0x8000000000000000L);
        assertSingleException(Double.longBitsToDouble(0x7FF8000000000001L), 0x7FF8000000000001L);
        assertSingleException(Double.POSITIVE_INFINITY, 0x7FF0000000000000L);
        assertSingleException(Double.NEGATIVE_INFINITY, 0xFFF0000000000000L);
    }

    @Test
    public void allExceptionVectorUsesZeroPlaceholder() {
        long firstNaN = 0x7FF8000000000001L;
        long secondNaN = 0xFFF8000000000002L;
        double[] values =
                new double[] {
                    Double.longBitsToDouble(firstNaN), Double.longBitsToDouble(secondNaN)
                };

        ParsedVector vector = singleVector(CODEC.encode(values), 2);

        assertEquals(0, vector.e());
        assertEquals(0, vector.f());
        assertEquals(2, vector.exceptionCount());
        assertEquals(0, vector.base());
        assertEquals(0, vector.width());
        assertArrayEquals(new long[] {0L, 0L}, vector.encoded());
        assertArrayEquals(new int[] {0, 1}, vector.positions());
        assertArrayEquals(new long[] {firstNaN, secondNaN}, vector.rawValues());
    }

    @Test
    public void middleExceptionKeepsPositionAndRawBits() {
        long nanBits = 0x7FF8000000000042L;
        double[] values = {1.0, Double.longBitsToDouble(nanBits), 2.0};

        ParsedVector vector = singleVector(CODEC.encode(values), 3);

        assertEquals(0, vector.e());
        assertEquals(0, vector.f());
        assertEquals(1, vector.exceptionCount());
        assertEquals(1, vector.base());
        assertEquals(1, vector.width());
        assertArrayEquals(new long[] {1L, 1L, 2L}, vector.encoded());
        assertArrayEquals(new int[] {1}, vector.positions());
        assertArrayEquals(new long[] {nanBits}, vector.rawValues());
        assertBitExact(values, reconstruct(vector));
    }

    @Test
    public void highPrecisionVectorBecomesMostlyExceptions() {
        double[] values = {0.1 + 0.2, Math.PI, Math.E, 1.0 / 3.0};

        ParsedVector vector = singleVector(CODEC.encode(values), 4);

        assertTrue(
                vector.exceptionCount() >= 3,
                "expected most values to be exceptions, got " + vector.exceptionCount());
        assertBitExact(values, reconstruct(vector));
    }

    @Test
    public void simpleDecimalsReconstructFromMetadata() {
        double[] values = {10.12, 123.45, 0.1, -0.5, 333.5};

        ParsedVector vector = singleVector(CODEC.encode(values), values.length);

        assertEquals(0, vector.exceptionCount());
        assertTrue(vector.e() <= 18, "e=" + vector.e());
        assertTrue(vector.f() <= vector.e(), "e=" + vector.e() + ", f=" + vector.f());
        assertBitExact(values, reconstruct(vector));
    }

    @Test
    public void multiVectorStreamUsesPartialLastVector() {
        double[] values = new double[VECTOR_SIZE + 1];
        for (int i = 0; i < values.length; i++) {
            values[i] = i * 0.25;
        }

        Parsed parsed = parse(CODEC.encode(values));

        assertEquals(values.length, parsed.count());
        assertEquals(2, parsed.vectors().size());
        assertEquals(VECTOR_SIZE, parsed.vectors().get(0).encoded().length);
        assertEquals(1, parsed.vectors().get(1).encoded().length);
        assertBitExact(values, reconstruct(parsed));
    }

    @Test
    public void randomizedStreamsReconstructFromMetadata() {
        long seed = 0x5EED_CAFEL;
        Random random = new Random(seed);

        for (int trial = 0; trial < 40; trial++) {
            int size = random.nextInt(1_500);
            double[] values = new double[size];
            for (int i = 0; i < size; i++) {
                switch (random.nextInt(3)) {
                    case 0 -> values[i] = Double.longBitsToDouble(random.nextLong());
                    case 1 -> values[i] = random.nextInt(1_000_000) / 100.0;
                    default -> values[i] = random.nextInt(1_000) * 0.25;
                }
            }

            Parsed parsed = parse(CODEC.encode(values));
            assertEquals(size, parsed.count());
            String message = "seed=" + seed + ", trial=" + trial + ", size=" + size;
            assertBitExact(values, reconstruct(parsed), message);
        }
    }

    private static ParsedVector singleVector(byte[] encoded, int expectedCount) {
        Parsed parsed = parse(encoded);
        assertEquals(expectedCount, parsed.count());
        assertEquals(1, parsed.vectors().size());
        return parsed.vectors().get(0);
    }

    private static void assertSingleException(double value, long rawBits) {
        ParsedVector vector = singleVector(CODEC.encode(new double[] {value}), 1);

        assertEquals(0, vector.e());
        assertEquals(0, vector.f());
        assertEquals(1, vector.exceptionCount());
        assertEquals(0, vector.base());
        assertEquals(0, vector.width());
        assertArrayEquals(new long[] {0L}, vector.encoded());
        assertArrayEquals(new int[] {0}, vector.positions());
        assertArrayEquals(new long[] {rawBits}, vector.rawValues());
        assertBitExact(new double[] {value}, reconstruct(vector));
    }

    private static Parsed parse(byte[] encoded) {
        BitCursor cursor = new BitCursor(encoded);
        assertEquals(3, cursor.read(8), "codec id");
        assertEquals(2, cursor.read(8), "version");
        int count = (int) cursor.read(32);

        List<ParsedVector> vectors = new ArrayList<>();
        int remaining = count;
        while (remaining > 0) {
            int n = Math.min(VECTOR_SIZE, remaining);
            int e = (int) cursor.read(5);
            int f = (int) cursor.read(5);
            int exceptionCount = (int) cursor.read(11);
            long base = cursor.read(64);
            int width = (int) cursor.read(7);

            long[] encodedValues = new long[n];
            for (int i = 0; i < n; i++) {
                encodedValues[i] = base + (width == 0 ? 0L : cursor.read(width));
            }

            int[] positions = new int[exceptionCount];
            for (int i = 0; i < exceptionCount; i++) {
                positions[i] = (int) cursor.read(10);
            }
            long[] rawValues = new long[exceptionCount];
            for (int i = 0; i < exceptionCount; i++) {
                rawValues[i] = cursor.read(64);
            }

            vectors.add(
                    new ParsedVector(
                            e,
                            f,
                            exceptionCount,
                            base,
                            width,
                            encodedValues,
                            positions,
                            rawValues));
            remaining -= n;
        }

        assertTrue(cursor.bitsRemaining() < 8, "trailing bits: " + cursor.bitsRemaining());
        while (cursor.bitsRemaining() > 0) {
            assertEquals(0, cursor.read(1), "padding bit");
        }
        return new Parsed(count, List.copyOf(vectors));
    }

    private static double[] reconstruct(Parsed parsed) {
        double[] values = new double[parsed.count()];
        int offset = 0;
        for (ParsedVector vector : parsed.vectors()) {
            double[] vectorValues = reconstruct(vector);
            System.arraycopy(vectorValues, 0, values, offset, vectorValues.length);
            offset += vector.encoded().length;
        }
        assertEquals(parsed.count(), offset);
        return values;
    }

    private static double[] reconstruct(ParsedVector vector) {
        double[] values = new double[vector.encoded().length];
        double factor = power(vector.f());
        double inverseExponent = power(-vector.e());
        for (int i = 0; i < values.length; i++) {
            values[i] = (double) vector.encoded()[i] * factor * inverseExponent;
        }
        for (int i = 0; i < vector.exceptionCount(); i++) {
            values[vector.positions()[i]] = Double.longBitsToDouble(vector.rawValues()[i]);
        }
        return values;
    }

    private static void assertBitExact(double[] expected, double[] actual) {
        assertBitExact(expected, actual, "");
    }

    private static void assertBitExact(double[] expected, double[] actual, String message) {
        assertArrayEquals(rawBits(expected), rawBits(actual), message);
    }

    private static long[] rawBits(double[] values) {
        long[] bits = new long[values.length];
        for (int i = 0; i < values.length; i++) {
            bits[i] = Double.doubleToRawLongBits(values[i]);
        }
        return bits;
    }

    private static double power(int exponent) {
        return Double.parseDouble("1e" + exponent);
    }

    private record Parsed(int count, List<ParsedVector> vectors) {}

    private record ParsedVector(
            int e,
            int f,
            int exceptionCount,
            long base,
            int width,
            long[] encoded,
            int[] positions,
            long[] rawValues) {}

    /** Reads bits most-significant bit first, independently of the production reader. */
    private static final class BitCursor {

        private final byte[] data;
        private int position;

        BitCursor(byte[] data) {
            this.data = data;
        }

        long read(int bits) {
            if (bits < 0 || bits > 64) {
                throw new IllegalArgumentException("bits=" + bits);
            }
            if (bits > bitsRemaining()) {
                throw new AssertionError("truncated test stream");
            }
            long result = 0;
            for (int i = 0; i < bits; i++) {
                int bit = (data[position >>> 3] >>> (7 - (position & 7))) & 1;
                result = (result << 1) | bit;
                position++;
            }
            return result;
        }

        int bitsRemaining() {
            return data.length * 8 - position;
        }
    }
}
