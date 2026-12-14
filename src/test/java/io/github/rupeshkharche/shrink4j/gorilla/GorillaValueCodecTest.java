package io.github.rupeshkharche.shrink4j.gorilla;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.rupeshkharche.shrink4j.CorruptDataException;
import io.github.rupeshkharche.shrink4j.internal.BitWriter;
import io.github.rupeshkharche.shrink4j.internal.Format;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Random;

public class GorillaValueCodecTest {

    private static final GorillaValueCodec CODEC = new GorillaValueCodec();
    private static final long ONE_BITS = 0x3FF0000000000000L;

    @Test
    public void emptyRoundTripsAndEncodesHeaderOnly() {
        byte[] encoded = CODEC.encode(new double[0]);

        assertEquals(6, encoded.length);
        assertArrayEquals(new byte[] {2, 2, 0, 0, 0, 0}, encoded);
        assertArrayEquals(new double[0], decode(encoded));
    }

    @Test
    public void singleValueRoundTripsAndUsesRawBits() {
        assertRoundTrip(0.0);
        assertRoundTrip(-0.0);
        assertRoundTrip(42.5);
        assertRoundTrip(Double.MIN_VALUE);
        assertRoundTrip(Double.MAX_VALUE);
        assertRoundTrip(Double.POSITIVE_INFINITY);
        assertRoundTrip(Double.NEGATIVE_INFINITY);

        assertEquals(14, CODEC.encode(new double[] {42.5}).length);
    }

    @Test
    public void specialValuesRoundTripBitExactly() {
        double[] values = {
            0.0,
            -0.0,
            1.0,
            -1.0,
            Double.MIN_VALUE,
            -Double.MIN_VALUE,
            Double.MAX_VALUE,
            -Double.MAX_VALUE,
            Double.POSITIVE_INFINITY,
            Double.NEGATIVE_INFINITY,
            Double.longBitsToDouble(0x000FFFFFFFFFFFFFL),
            Double.longBitsToDouble(0x800FFFFFFFFFFFFFL)
        };

        assertRoundTrip(values, "special values");
    }

    @Test
    public void preservesNanPayloads() {
        double[] values = {
            Double.longBitsToDouble(0x7FF8000000000001L),
            Double.longBitsToDouble(0x7FF80000DEADBEEFL),
            Double.longBitsToDouble(0xFFF8000000000001L),
            Double.longBitsToDouble(0x7FF0000000000001L),
            Double.longBitsToDouble(0x7FFFFFFFFFFFFFFFL),
            Double.longBitsToDouble(0xFFFFFFFFFFFFFFFFL)
        };

        assertRoundTrip(values, "NaN payloads");
    }

    @Test
    public void twoValuesRoundTrip() {
        assertRoundTrip(1.0, 1.0);
        assertRoundTrip(1.0, 2.0);
        assertRoundTrip(-0.0, 0.0);
        assertRoundTrip(
                Double.longBitsToDouble(0x7FF8000000000001L),
                Double.longBitsToDouble(0x7FF8000000000002L));

        assertEquals(15, CODEC.encode(new double[] {1.0, 1.0}).length);
        assertEquals(17, CODEC.encode(new double[] {1.0, 2.0}).length);
    }

    @Test
    public void goldenVectorForEqualValues() {
        byte[] encoded = CODEC.encode(new double[] {1.0, 1.0});
        String expected = header(2) + binary(ONE_BITS) + "0";

        assertArrayEquals(bitsToBytes(expected), encoded);
        assertBitExact(new double[] {1.0, 1.0}, decode(encoded));
    }

    @Test
    public void goldenVectorForNewWindow() {
        byte[] encoded = CODEC.encode(new double[] {1.0, 2.0});
        String expected =
                header(2)
                        + binary(ONE_BITS)
                        + "11"
                        + binary(1, 5)
                        + binary(11, 6)
                        + binary(2047, 11);

        assertArrayEquals(bitsToBytes(expected), encoded);
        assertBitExact(new double[] {1.0, 2.0}, decode(encoded));
    }

    @Test
    public void goldenVectorForReusedWindow() {
        byte[] encoded = CODEC.encode(new double[] {1.0, 2.0, 8.0});
        String expected =
                header(3)
                        + binary(ONE_BITS)
                        + "11"
                        + binary(1, 5)
                        + binary(11, 6)
                        + binary(2047, 11)
                        + "10"
                        + binary(2, 11);

        assertArrayEquals(bitsToBytes(expected), encoded);
        assertBitExact(new double[] {1.0, 2.0, 8.0}, decode(encoded));
    }

    @Test
    public void goldenVectorForZeroXorThenNewWindow() {
        byte[] encoded = CODEC.encode(new double[] {1.0, 1.0, 2.0});
        String expected =
                header(3)
                        + binary(ONE_BITS)
                        + "0"
                        + "11"
                        + binary(1, 5)
                        + binary(11, 6)
                        + binary(2047, 11);

        assertArrayEquals(bitsToBytes(expected), encoded);
        assertBitExact(new double[] {1.0, 1.0, 2.0}, decode(encoded));
    }

    @Test
    public void goldenVectorForCappedLeadingZeros() {
        double[] values = {0.0, Double.longBitsToDouble(1L)};
        String expected =
                header(2) + binary(0L) + "11" + binary(31, 5) + binary(33, 6) + binary(1L, 33);

        assertArrayEquals(bitsToBytes(expected), CODEC.encode(values));
        assertBitExact(values, decode(CODEC.encode(values)));
    }

    @Test
    public void goldenVectorForReusingCappedWindow() {
        double[] values = {0.0, Double.longBitsToDouble(1L), Double.longBitsToDouble(2L)};
        String expected =
                header(3)
                        + binary(0L)
                        + "11"
                        + binary(31, 5)
                        + binary(33, 6)
                        + binary(1L, 33)
                        + "10"
                        + binary(3L, 33);

        assertArrayEquals(bitsToBytes(expected), CODEC.encode(values));
        assertBitExact(values, decode(CODEC.encode(values)));
    }

    @Test
    public void windowLengthOneRoundTrips() {
        double[] values = {0.0, Double.longBitsToDouble(1L << 40)};
        String expected =
                header(2) + binary(0L) + "11" + binary(23, 5) + binary(1, 6) + binary(1L, 1);

        assertArrayEquals(bitsToBytes(expected), CODEC.encode(values));
        assertBitExact(values, decode(CODEC.encode(values)));
    }

    @Test
    public void windowLength64RoundTrips() {
        double[] values = {0.0, Double.longBitsToDouble(0x8000000000000001L)};
        String expected =
                header(2)
                        + binary(0L)
                        + "11"
                        + binary(0, 5)
                        + binary(0, 6)
                        + binary(0x8000000000000001L);

        assertArrayEquals(bitsToBytes(expected), CODEC.encode(values));
        assertBitExact(values, decode(CODEC.encode(values)));
    }

    @Test
    public void structuredSeriesRoundTrip() {
        double[] constant = new double[1_000];
        Arrays.fill(constant, 3.14);
        byte[] encoded = CODEC.encode(constant);
        assertBitExact(constant, decode(encoded), "constant");
        assertTrue(encoded.length < 200, "constant series length was " + encoded.length);

        double[] ramp = new double[1_000];
        for (int i = 0; i < ramp.length; i++) {
            ramp[i] = i * 0.5;
        }
        assertRoundTrip(ramp, "ramp");

        Random random = new Random(0xBEEFL);
        double[] jittered = new double[1_000];
        double current = 1_000.0;
        for (int i = 0; i < jittered.length; i++) {
            current += 1.0 + random.nextDouble() * 0.001;
            jittered[i] = current;
        }
        assertRoundTrip(jittered, "jittered");
    }

    @Test
    public void randomizedValuesRoundTripBitExactly() {
        long seed = 0x5EEDL;
        Random random = new Random(seed);

        for (int trial = 0; trial < 300; trial++) {
            int size = random.nextInt(2_000);
            double[] values = new double[size];
            for (int i = 0; i < size; i++) {
                values[i] = Double.longBitsToDouble(random.nextLong());
            }

            String message = "seed=" + seed + ", trial=" + trial + ", size=" + size;
            assertBitExact(values, decode(CODEC.encode(values)), message);
        }
    }

    @Test
    public void rejectsNullInputs() {
        assertThrows(IllegalArgumentException.class, () -> CODEC.encode((double[]) null));
        assertThrows(IllegalArgumentException.class, () -> CODEC.decode((byte[]) null));
    }

    @Test
    public void rejectsWrongHeaders() {
        BitWriter wrongId = new BitWriter();
        Format.writeHeader(wrongId, Format.CODEC_GORILLA_TIMESTAMP, 0);
        assertThrows(CorruptDataException.class, () -> decode(wrongId.toByteArray()));

        assertThrows(CorruptDataException.class, () -> decode(new byte[] {2, 0, 0, 0, 0, 0}));
        assertThrows(CorruptDataException.class, () -> decode(new byte[] {2, 1, 0, 0, 0, 0}));
        assertThrows(CorruptDataException.class, () -> decode(new byte[] {2, 3, 0, 0, 0, 0}));
    }

    @Test
    public void rejectsTruncatedHeader() {
        byte[] valid = {2, 2, 0, 0, 0, 0};

        for (int length = 0; length < valid.length; length++) {
            byte[] encoded = Arrays.copyOf(valid, length);
            assertThrows(CorruptDataException.class, () -> decode(encoded), "length=" + length);
        }
    }

    @Test
    public void rejectsTruncatedPayloads() {
        assertThrows(CorruptDataException.class, () -> decode(headerOnly(1)));
        assertThrows(CorruptDataException.class, () -> decode(headerOnly(2)));

        BitWriter missingSecondValue = new BitWriter();
        Format.writeHeader(missingSecondValue, Format.CODEC_GORILLA_VALUE, 2);
        missingSecondValue.writeBits(0L, 64);
        assertThrows(CorruptDataException.class, () -> decode(missingSecondValue.toByteArray()));

        BitWriter truncatedWindow = new BitWriter();
        Format.writeHeader(truncatedWindow, Format.CODEC_GORILLA_VALUE, 3);
        truncatedWindow.writeBits(0L, 64);
        truncatedWindow.writeBits(0b11L, 2);
        truncatedWindow.writeBits(0L, 5);
        truncatedWindow.writeBits(63L, 6);
        truncatedWindow.writeBits(0xDEAD_BEEFL, 32);
        assertThrows(CorruptDataException.class, () -> decode(truncatedWindow.toByteArray()));
    }

    @Test
    public void rejectsInvalidWindows() {
        BitWriter reuseBeforeWindow = new BitWriter();
        Format.writeHeader(reuseBeforeWindow, Format.CODEC_GORILLA_VALUE, 2);
        reuseBeforeWindow.writeBits(0L, 64);
        reuseBeforeWindow.writeBits(0b10L, 2);
        assertThrows(CorruptDataException.class, () -> decode(reuseBeforeWindow.toByteArray()));

        BitWriter invalidLength = new BitWriter();
        Format.writeHeader(invalidLength, Format.CODEC_GORILLA_VALUE, 3);
        invalidLength.writeBits(0L, 64);
        invalidLength.writeBits(0b11L, 2);
        invalidLength.writeBits(31L, 5);
        invalidLength.writeBits(63L, 6);
        assertThrows(CorruptDataException.class, () -> decode(invalidLength.toByteArray()));
    }

    @Test
    public void rejectsCountsBeyondPayloadWithoutAllocation() {
        BitWriter hugeCount = new BitWriter();
        Format.writeHeader(hugeCount, Format.CODEC_GORILLA_VALUE, Integer.MAX_VALUE);
        assertThrows(CorruptDataException.class, () -> decode(hugeCount.toByteArray()));

        BitWriter missingValues = new BitWriter();
        Format.writeHeader(missingValues, Format.CODEC_GORILLA_VALUE, 3);
        missingValues.writeBits(0L, 64);
        assertThrows(CorruptDataException.class, () -> decode(missingValues.toByteArray()));
    }

    @Test
    public void rejectsTrailingData() {
        byte[] twoValues = CODEC.encode(new double[] {1.0, 2.0});
        byte[] appended = Arrays.copyOf(twoValues, twoValues.length + 1);
        assertThrows(CorruptDataException.class, () -> decode(appended));

        byte[] equalValues = CODEC.encode(new double[] {1.0, 1.0});
        byte[] nonZeroPadding = equalValues.clone();
        nonZeroPadding[nonZeroPadding.length - 1] |= 1;
        assertThrows(CorruptDataException.class, () -> decode(nonZeroPadding));
    }

    private static double[] decode(byte[] encoded) {
        return CODEC.decode(encoded);
    }

    private static void assertRoundTrip(double... values) {
        assertBitExact(values, decode(CODEC.encode(values)));
    }

    private static void assertRoundTrip(double[] values, String message) {
        assertBitExact(values, decode(CODEC.encode(values)), message);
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

    private static String header(int count) {
        return binary(2, 8) + binary(2, 8) + binary(count, 32);
    }

    private static String binary(long value) {
        return binary(value, 64);
    }

    private static String binary(long value, int width) {
        String bits = Long.toBinaryString(value);
        if (bits.length() > width) {
            bits = bits.substring(bits.length() - width);
        }
        return "0".repeat(width - bits.length()) + bits;
    }

    private static byte[] bitsToBytes(String bits) {
        byte[] bytes = new byte[(bits.length() + 7) / 8];

        for (int i = 0; i < bits.length(); i++) {
            if (bits.charAt(i) == '1') {
                bytes[i / 8] |= (byte) (1 << (7 - (i & 7)));
            }
        }

        return bytes;
    }

    private static byte[] headerOnly(int count) {
        BitWriter writer = new BitWriter();
        Format.writeHeader(writer, Format.CODEC_GORILLA_VALUE, count);
        return writer.toByteArray();
    }
}
