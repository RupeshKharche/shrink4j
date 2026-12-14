package io.github.rupeshkharche.shrink4j.alp;

import static org.junit.jupiter.api.Assertions.assertThrows;

import io.github.rupeshkharche.shrink4j.CorruptDataException;
import io.github.rupeshkharche.shrink4j.internal.BitWriter;
import io.github.rupeshkharche.shrink4j.internal.Format;

import org.junit.jupiter.api.Test;

import java.util.Arrays;

/** Rejects malformed ALP streams without allocating or decoding bogus data. */
public class AlpCorruptInputTest {

    private static final AlpCodec CODEC = new AlpCodec();

    @Test
    public void rejectsTruncatedHeader() {
        byte[] valid = {3, 2, 0, 0, 0, 0};

        for (int length = 0; length < valid.length; length++) {
            byte[] encoded = Arrays.copyOf(valid, length);
            assertCorrupt(encoded, "length=" + length);
        }
    }

    @Test
    public void rejectsWrongCodecAndVersion() {
        BitWriter wrongCodec = new BitWriter();
        Format.writeHeader(wrongCodec, Format.CODEC_GORILLA_VALUE, 0);
        assertCorrupt(wrongCodec.toByteArray());

        BitWriter wrongVersion = new BitWriter();
        wrongVersion.writeBits(Format.CODEC_ALP, 8);
        wrongVersion.writeBits(3, 8);
        wrongVersion.writeBits(0, 32);
        assertCorrupt(wrongVersion.toByteArray());
    }

    @Test
    public void rejectsCountsBeyondLimitsOrPayload() {
        assertCorrupt(header(AlpCodec.MAX_VALUES + 1).toByteArray());
        assertCorrupt(header(Integer.MAX_VALUE).toByteArray());
        assertCorrupt(header(1).toByteArray());
        assertCorrupt(header(1025).toByteArray());
    }

    @Test
    public void rejectsInvalidVectorMetadata() {
        assertCorrupt(withMetadata(19, 0, 0, 0L, 0).toByteArray());
        assertCorrupt(withMetadata(0, 1, 0, 0L, 0).toByteArray());
        assertCorrupt(withMetadata(0, 0, 2, 0L, 0).toByteArray());
        assertCorrupt(withMetadata(0, 0, 0, 0L, 65).toByteArray());
    }

    @Test
    public void rejectsTruncatedVectorMetadata() {
        BitWriter writer = header(1);
        writer.writeBits(0, 5);
        writer.writeBits(0, 5);
        assertCorrupt(writer.toByteArray());
    }

    @Test
    public void rejectsTruncatedPayloads() {
        BitWriter deltas = withMetadata(0, 0, 0, 0L, 64);
        deltas.writeBits(0L, 64);
        byte[] fullDeltas = deltas.toByteArray();
        assertCorrupt(Arrays.copyOf(fullDeltas, fullDeltas.length - 2));

        BitWriter positions = withMetadata(0, 0, 1, 0L, 0);
        assertCorrupt(positions.toByteArray());

        BitWriter rawValues = withMetadata(0, 0, 1, 1L, 0);
        rawValues.writeBits(0, 10);
        rawValues.writeBits(0L, 64);
        byte[] fullRawValues = rawValues.toByteArray();
        assertCorrupt(Arrays.copyOf(fullRawValues, fullRawValues.length - 1));
    }

    @Test
    public void rejectsInvalidExceptionRecords() {
        BitWriter outOfRange = withMetadata(0, 0, 1, 1L, 0);
        outOfRange.writeBits(1, 10);
        outOfRange.writeBits(0L, 64);
        assertCorrupt(outOfRange.toByteArray());

        BitWriter duplicate = withMetadata(0, 0, 2, 1L, 0);
        duplicate.writeBits(1, 10);
        duplicate.writeBits(1, 10);
        duplicate.writeBits(0L, 64);
        duplicate.writeBits(0L, 64);
        assertCorrupt(duplicate.toByteArray());
    }

    @Test
    public void rejectsTrailingBytes() {
        byte[] encoded = CODEC.encode(new double[] {0.0});
        byte[] appended = Arrays.copyOf(encoded, encoded.length + 1);
        assertCorrupt(appended);
    }

    @Test
    public void rejectsNonZeroPadding() {
        byte[] encoded = CODEC.encode(new double[] {0.0});
        encoded[encoded.length - 1] |= 1;
        assertCorrupt(encoded);
    }

    private static BitWriter header(int count) {
        BitWriter writer = new BitWriter();
        Format.writeHeader(writer, Format.CODEC_ALP, count);
        return writer;
    }

    private static BitWriter withMetadata(int e, int f, int exceptionCount, long base, int width) {
        BitWriter writer = header(1);
        writer.writeBits(e, 5);
        writer.writeBits(f, 5);
        writer.writeBits(exceptionCount, 11);
        writer.writeBits(base, 64);
        writer.writeBits(width, 7);
        return writer;
    }

    private static void assertCorrupt(byte[] encoded) {
        assertCorrupt(encoded, "");
    }

    private static void assertCorrupt(byte[] encoded, String message) {
        assertThrows(CorruptDataException.class, () -> CODEC.decode(encoded), message);
    }
}
