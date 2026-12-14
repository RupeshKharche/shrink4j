package io.github.rupeshkharche.shrink4j.gorilla;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * Cross-checks the Gorilla XOR value bit layer against {@code dgryski/go-tsz}.
 *
 * <p>The reference streams were produced by a standalone Go program using go-tsz commit {@code
 * 03b7d791f4fe79270d114e1ea6929332dbf028b7}:
 *
 * <pre>{@code
 * s := tsz.New(10)
 * for i, v := range values {
 *     s.Push(uint32(11+i), v)
 * }
 * s.Finish()
 * }</pre>
 *
 * <p>The timestamps are consecutive, so every value after the first is preceded by a single zero
 * delta-of-delta bit. The parser below strips those bits and extracts the value segments. Match
 * means: identical first-value bits, identical XOR control/window bits, and identical decoded raw
 * 64-bit patterns. Full streams are not byte-comparable because go-tsz interleaves timestamps and
 * writes its own base-timestamp prefix, while shrink4j uses the shared 48-bit header and a
 * values-only stream.
 */
public class GorillaValueReferenceTest {

    private static final GorillaValueCodec CODEC = new GorillaValueCodec();

    private static final ReferenceCase[] CASES = {
        new ReferenceCase("same", "0000000a0004ffc0000000000000fffffffff0", 1.0, 1.0),
        new ReferenceCase("new window", "0000000a0004ffc000000000000184bfffffffffffe0", 1.0, 2.0),
        new ReferenceCase(
                "reused window", "0000000a0004ffc000000000000184bffe8017ffffffff80", 1.0, 2.0, 8.0),
        new ReferenceCase(
                "zero then new window",
                "0000000a0004ffc0000000000000612ffffffffffff8",
                1.0,
                1.0,
                2.0),
        new ReferenceCase(
                "capped leading zeros",
                "0000000a00040000000000000001fe100000000fffffffff80",
                0.0,
                Double.longBitsToDouble(1L)),
        new ReferenceCase(
                "capped window reused",
                "0000000a00040000000000000001fe100000000a00000001fffffffff8",
                0.0,
                Double.longBitsToDouble(1L),
                Double.longBitsToDouble(2L)),
        new ReferenceCase(
                "mixed",
                "0000000a0004ffc000000000000184bffe8010800a00fffffffffe",
                1.0,
                2.0,
                8.0,
                8.0,
                16.0,
                32.0)
    };

    @Test
    public void valueBitsMatchGoTszReferenceStreams() {
        for (ReferenceCase testCase : CASES) {
            ParsedReference reference = parseReference(testCase);
            assertBitExact(testCase.values(), reference.values(), testCase.name());

            String expected =
                    header(testCase.values().length)
                            + reference.firstBits()
                            + reference.valueSegments();
            byte[] encoded = CODEC.encode(testCase.values());

            assertArrayEquals(bitsToBytes(expected), encoded, testCase.name());
            assertBitExact(testCase.values(), CODEC.decode(encoded), testCase.name());
        }
    }

    private static ParsedReference parseReference(ReferenceCase testCase) {
        String streamBits = bits(testCase.streamHex());
        Cursor cursor = new Cursor(streamBits);
        cursor.readString(32); // go-tsz base timestamp
        cursor.readString(14); // first timestamp delta
        String firstBits = cursor.readString(64);
        long previousBits = Long.parseUnsignedLong(firstBits, 2);
        double[] values = new double[testCase.values().length];
        values[0] = Double.longBitsToDouble(previousBits);

        StringBuilder segments = new StringBuilder();
        boolean hasWindow = false;
        int leading = 0;
        int trailing = 0;
        int length = 0;

        for (int i = 1; i < values.length; i++) {
            assertEquals(
                    '0',
                    cursor.readBit(),
                    "unexpected timestamp delta-of-delta in " + testCase.name());

            int start = cursor.position();
            if (cursor.readBit() == '1') {
                long xor;
                if (cursor.readBit() == '0') {
                    assertTrue(hasWindow, "reuse before window in " + testCase.name());
                    xor = cursor.readLong(length) << trailing;
                } else {
                    leading = cursor.readInt(5);
                    int encodedLength = cursor.readInt(6);
                    length = encodedLength == 0 ? 64 : encodedLength;
                    assertTrue(leading + length <= 64, "invalid window in " + testCase.name());
                    trailing = 64 - leading - length;
                    xor = cursor.readLong(length) << trailing;
                    hasWindow = true;
                }
                previousBits ^= xor;
            }

            values[i] = Double.longBitsToDouble(previousBits);
            segments.append(streamBits, start, cursor.position());
        }

        return new ParsedReference(firstBits, segments.toString(), values);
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

    private static String binary(long value, int width) {
        String bits = Long.toBinaryString(value);
        if (bits.length() > width) {
            bits = bits.substring(bits.length() - width);
        }
        return "0".repeat(width - bits.length()) + bits;
    }

    private static String bits(String hex) {
        StringBuilder result = new StringBuilder(hex.length() * 4);
        for (int i = 0; i < hex.length(); i++) {
            int value = Character.digit(hex.charAt(i), 16);
            for (int bit = 3; bit >= 0; bit--) {
                result.append((value >>> bit) & 1);
            }
        }
        return result.toString();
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

    private record ReferenceCase(String name, String streamHex, double... values) {}

    private record ParsedReference(String firstBits, String valueSegments, double[] values) {}

    private static final class Cursor {

        private final String bits;
        private int position;

        Cursor(String bits) {
            this.bits = bits;
        }

        int position() {
            return position;
        }

        char readBit() {
            assertTrue(position < bits.length(), "reference stream truncated");
            return bits.charAt(position++);
        }

        int readInt(int width) {
            return Integer.parseInt(readString(width), 2);
        }

        long readLong(int width) {
            return Long.parseUnsignedLong(readString(width), 2);
        }

        String readString(int width) {
            assertTrue(position + width <= bits.length(), "reference stream truncated");
            String value = bits.substring(position, position + width);
            position += width;
            return value;
        }
    }
}
