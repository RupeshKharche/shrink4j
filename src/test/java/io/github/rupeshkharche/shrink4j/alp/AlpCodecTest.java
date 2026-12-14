package io.github.rupeshkharche.shrink4j.alp;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Random;

public class AlpCodecTest {

    private static final AlpCodec CODEC = new AlpCodec();
    private static final double NEGATIVE_EDGE = -9223372036854774784.0;
    private static final double POSITIVE_EDGE = 9223372036854774784.0;

    @Test
    public void emptyInputProducesHeaderOnly() {
        byte[] encoded = CODEC.encode(new double[0]);

        assertEquals(6, encoded.length);
        assertArrayEquals(new byte[] {3, 2, 0, 0, 0, 0}, encoded);
        assertArrayEquals(new double[0], CODEC.decode(encoded));
    }

    @Test
    public void zeroRoundTripsWithZeroWidth() {
        byte[] encoded = CODEC.encode(new double[] {0.0});

        assertEquals(18, encoded.length);
        assertBitExact(new double[] {0.0}, CODEC.decode(encoded));
    }

    @Test
    public void simpleDecimalsRoundTrip() {
        double[] values = {10.12, 123.45, 0.1, -0.5, 333.5};

        assertRoundTrip(values, "simple decimals");
    }

    @Test
    public void integersRoundTrip() {
        double[] values = {-3.0, -2.0, -1.0, 0.0, 1.0, 2.0, 3.0};

        assertRoundTrip(values, "integers");
    }

    @Test
    public void repeatedDecimalCompressesToZeroWidth() {
        double[] values = new double[1024];
        Arrays.fill(values, 123.45);

        byte[] encoded = CODEC.encode(values);

        assertTrue(encoded.length < 100, "encoded length was " + encoded.length);
        assertBitExact(values, CODEC.decode(encoded));
    }

    @Test
    public void specialValuesRoundTripBitExactly() {
        double[] values = {
            0.0,
            -0.0,
            Double.MIN_VALUE,
            -Double.MIN_VALUE,
            Double.MAX_VALUE,
            -Double.MAX_VALUE,
            Double.POSITIVE_INFINITY,
            Double.NEGATIVE_INFINITY,
            Double.longBitsToDouble(0x7FF8000000000001L),
            Double.longBitsToDouble(0xFFF80000DEADBEEFL),
            Double.longBitsToDouble(0x7FF0000000000001L),
            Double.longBitsToDouble(0xFFFFFFFFFFFFFFFFL)
        };

        assertRoundTrip(values, "special values");
    }

    @Test
    public void nanPayloadsSurviveAsExceptions() {
        double[] values = {
            Double.longBitsToDouble(0x7FF8000000000001L),
            Double.longBitsToDouble(0x7FF8000000000002L),
            Double.longBitsToDouble(0xFFF8000000000001L),
            Double.longBitsToDouble(0x7FF0000000000001L),
            Double.longBitsToDouble(0x7FFFFFFFFFFFFFFFL)
        };

        assertRoundTrip(values, "NaN payloads");
    }

    @Test
    public void singleExceptionValuesRoundTripBitExactly() {
        double[] values = {
            -0.0,
            Double.longBitsToDouble(0x7FF8000000000001L),
            Double.POSITIVE_INFINITY,
            Double.NEGATIVE_INFINITY
        };

        for (double value : values) {
            String message = "value bits=0x" + Long.toHexString(Double.doubleToRawLongBits(value));
            assertRoundTrip(new double[] {value}, message);
        }
    }

    @Test
    public void extremeLongRangeValuesRoundTrip() {
        double[] values = {NEGATIVE_EDGE, POSITIVE_EDGE};

        assertRoundTrip(values, "64-bit width range");
    }

    @Test
    public void vectorBoundariesRoundTrip() {
        for (int size : new int[] {1, 1023, 1024, 1025, 2049}) {
            double[] values = new double[size];
            for (int i = 0; i < size; i++) {
                values[i] = i * 0.25;
            }

            assertRoundTrip(values, "size=" + size);
        }
    }

    @Test
    public void randomizedValuesRoundTripBitExactly() {
        long seed = 0xA1B2C3L;
        Random random = new Random(seed);

        for (int trial = 0; trial < 60; trial++) {
            int size = random.nextInt(1_500);
            double[] values = new double[size];
            for (int i = 0; i < size; i++) {
                switch (random.nextInt(3)) {
                    case 0 -> values[i] = Double.longBitsToDouble(random.nextLong());
                    case 1 -> values[i] = random.nextInt(1_000_000) / 100.0;
                    default -> values[i] = random.nextInt(1_000) * 0.25;
                }
            }

            String message = "seed=" + seed + ", trial=" + trial + ", size=" + size;
            assertBitExact(values, CODEC.decode(CODEC.encode(values)), message);
        }
    }

    @Test
    public void rejectsNullInputs() {
        assertThrows(IllegalArgumentException.class, () -> CODEC.encode(null));
        assertThrows(IllegalArgumentException.class, () -> CODEC.decode(null));
    }

    private static void assertRoundTrip(double[] values, String message) {
        assertBitExact(values, CODEC.decode(CODEC.encode(values)), message);
    }

    private static void assertBitExact(double[] expected, double[] actual) {
        assertArrayEquals(rawBits(expected), rawBits(actual));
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
}
