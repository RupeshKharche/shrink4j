package io.github.rupeshkharche.shrink4j.alp;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import java.util.Arrays;

/**
 * Cross-validates ALP decimal vectors against the {@code cwida/ALP} reference implementation.
 *
 * <p>Reference data was produced with commit {@code 31ca0ed11c93c99d3f5b5c30e01a3e1c3832d3ce},
 * compiled with g++ 14.2.0. The harness called {@code alp::encoder<double>::init} on 1024 values,
 * then {@code encoder::encode} and {@code encoder::analyze_ffor}, and decoded the reference
 * integers with {@code decoder<double>::decode} plus {@code patch_exceptions}. Every ALP-scheme
 * case decoded with zero raw-bit mismatches.
 *
 * <p>Only decoded values and selected parameters are comparable. The reference uses FastLanes
 * packing, 16-bit exception positions, a rowgroup sampler with a top-5 {@code (e, f)} shortlist,
 * and prefers larger {@code (e, f)} pairs on ties. shrink4j uses its own bit layout, 10-bit
 * positions, an exhaustive per-vector search, and prefers smaller pairs on ties. Therefore complete
 * bytes and, in general, the selected pair cannot match.
 *
 * <p>The cases below cover: metadata match with different pairs (constant, integers), an exact pair
 * and metadata match including every encoded integer (cents), and documented pair-dependent
 * exception differences (mixed, high). For a thirds vector the reference selector switched to
 * ALP_RD, which is out of scope; no ALP-decimal reference output exists for that case.
 */
public class AlpReferenceTest {

    private static final AlpCodec CODEC = new AlpCodec();
    private static final int VECTOR_SIZE = 1024;

    @Test
    public void constantMatchesReferenceMetadataWithDifferentPair() {
        double[] values = filled(123.45);
        byte[] encoded = CODEC.encode(values);
        ParsedVector vector = parseSingleVector(encoded, values.length);

        // cwida/ALP selected (16, 14); both pairs scale by 10^2, so metadata is identical.
        assertEquals(2, vector.e());
        assertEquals(0, vector.f());
        assertEquals(0, vector.exceptionCount());
        assertEquals(12345, vector.base());
        assertEquals(0, vector.width());
        for (long value : vector.encoded()) {
            assertEquals(12345, value);
        }
        assertBitExact(values, CODEC.decode(encoded), "constant");
    }

    @Test
    public void integersMatchReferenceMetadataWithDifferentPair() {
        double[] values = new double[VECTOR_SIZE];
        double[] cycle = {1.0, 2.0, 8.0};
        for (int i = 0; i < values.length; i++) {
            values[i] = cycle[i % cycle.length];
        }

        byte[] encoded = CODEC.encode(values);
        ParsedVector vector = parseSingleVector(encoded, values.length);

        // cwida/ALP selected (18, 18); both pairs scale by 10^0, so metadata is identical.
        assertEquals(0, vector.e());
        assertEquals(0, vector.f());
        assertEquals(0, vector.exceptionCount());
        assertEquals(1, vector.base());
        assertEquals(3, vector.width());
        for (int i = 0; i < values.length; i++) {
            assertEquals((long) cycle[i % cycle.length], vector.encoded()[i], "index " + i);
        }
        assertBitExact(values, CODEC.decode(encoded), "integers");
    }

    @Test
    public void centsMatchReferencePairMetadataAndEveryEncodedInteger() {
        double[] values = new double[VECTOR_SIZE];
        int[] cents = new int[VECTOR_SIZE];
        for (int i = 0; i < values.length; i++) {
            cents[i] = (i * 7919 + 13) % 100000;
            values[i] = cents[i] / 100.0;
        }

        byte[] encoded = CODEC.encode(values);
        ParsedVector vector = parseSingleVector(encoded, values.length);

        // Strongest match: cwida/ALP selected the same pair and reported the same metadata.
        assertEquals(14, vector.e());
        assertEquals(12, vector.f());
        assertEquals(0, vector.exceptionCount());
        assertEquals(13, vector.base());
        assertEquals(17, vector.width());
        for (int i = 0; i < values.length; i++) {
            assertEquals(cents[i], vector.encoded()[i], "index " + i);
        }
        assertBitExact(values, CODEC.decode(encoded), "cents");
    }

    @Test
    public void mixedVectorDocumentsReferenceExceptionDifference() {
        double[] values = filled(123.45);
        values[0] = Double.longBitsToDouble(0x7FF8000000000000L);
        values[1] = Double.longBitsToDouble(0xFFF8000000000000L);
        values[2] = Double.POSITIVE_INFINITY;
        values[3] = Double.NEGATIVE_INFINITY;
        values[4] = -0.0;
        values[5] = Double.longBitsToDouble(1L);
        values[6] = Double.MAX_VALUE * 0.0;
        values[7] = 0.1 + 0.2;
        values[8] = 1.2345678901234567;
        values[9] = Math.nextAfter(123.45, 124.0);
        values[10] = Double.MIN_NORMAL;

        byte[] encoded = CODEC.encode(values);
        ParsedVector vector = parseSingleVector(encoded, values.length);

        // cwida/ALP selected (16, 14) and stored 10 exceptions at 0,1,2,3,4,5,7,8,9,10.
        // shrink4j selects (9, 7), which encodes 0.1 + 0.2 exactly, so position 7 is not an
        // exception. All other metadata matches the reference.
        assertEquals(9, vector.e());
        assertEquals(7, vector.f());
        assertEquals(9, vector.exceptionCount());
        assertEquals(0, vector.base());
        assertEquals(14, vector.width());
        assertArrayEquals(new int[] {0, 1, 2, 3, 4, 5, 8, 9, 10}, vector.positions());
        assertExceptionBitsMatchInput(values, vector);
        assertBitExact(values, CODEC.decode(encoded), "mixed");
    }

    @Test
    public void highPrecisionMixMatchesReferenceExceptionsWithDifferentScale() {
        double[] values = filled(123.45);
        for (int i = 0; i < values.length; i += 10) {
            values[i] = 0.1 + (double) i * 1e-17;
        }

        byte[] encoded = CODEC.encode(values);
        ParsedVector vector = parseSingleVector(encoded, values.length);

        // cwida/ALP selected (16, 14), base 12345, the same 103 exceptions, and width 0.
        // shrink4j selects (12, 0); its base is scaled by 10^10, but the affected positions and
        // raw exception bits are identical.
        assertEquals(12, vector.e());
        assertEquals(0, vector.f());
        assertEquals(103, vector.exceptionCount());
        assertEquals(123450000000000L, vector.base());
        assertEquals(0, vector.width());

        int[] expectedPositions = new int[103];
        for (int i = 0; i < expectedPositions.length; i++) {
            expectedPositions[i] = i * 10;
        }
        assertArrayEquals(expectedPositions, vector.positions());
        assertExceptionBitsMatchInput(values, vector);
        assertBitExact(values, CODEC.decode(encoded), "high precision mix");
    }

    private static void assertExceptionBitsMatchInput(double[] values, ParsedVector vector) {
        for (int i = 0; i < vector.exceptionCount(); i++) {
            int position = vector.positions()[i];
            assertEquals(
                    Double.doubleToRawLongBits(values[position]),
                    vector.rawValues()[i],
                    "exception at index " + position);
        }
    }

    private static ParsedVector parseSingleVector(byte[] encoded, int expectedCount) {
        BitCursor cursor = new BitCursor(encoded);
        assertEquals(3, cursor.read(8), "codec id");
        assertEquals(2, cursor.read(8), "version");
        assertEquals(expectedCount, (int) cursor.read(32), "count");

        int e = (int) cursor.read(5);
        int f = (int) cursor.read(5);
        int exceptionCount = (int) cursor.read(11);
        long base = cursor.read(64);
        int width = (int) cursor.read(7);

        long[] encodedValues = new long[expectedCount];
        for (int i = 0; i < expectedCount; i++) {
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

        assertTrue(cursor.bitsRemaining() < 8, "trailing bits: " + cursor.bitsRemaining());
        while (cursor.bitsRemaining() > 0) {
            assertEquals(0, cursor.read(1), "padding bit");
        }

        return new ParsedVector(
                e, f, exceptionCount, base, width, encodedValues, positions, rawValues);
    }

    private static double[] filled(double value) {
        double[] values = new double[VECTOR_SIZE];
        Arrays.fill(values, value);
        return values;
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
