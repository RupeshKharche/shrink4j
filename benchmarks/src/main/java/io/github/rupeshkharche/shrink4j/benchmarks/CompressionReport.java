package io.github.rupeshkharche.shrink4j.benchmarks;

import io.github.rupeshkharche.shrink4j.alp.AlpCodec;
import io.github.rupeshkharche.shrink4j.gorilla.GorillaTimestampCodec;
import io.github.rupeshkharche.shrink4j.gorilla.GorillaValueCodec;

import java.util.Locale;

/**
 * Prints encoded sizes and compression ratios for the benchmark datasets, and verifies every
 * round-trip bit-exactly before reporting.
 */
public final class CompressionReport {

    private static final GorillaValueCodec GORILLA_VALUES = new GorillaValueCodec();
    private static final AlpCodec ALP = new AlpCodec();
    private static final GorillaTimestampCodec GORILLA_TIMESTAMPS = new GorillaTimestampCodec();

    private CompressionReport() {}

    public static void main(String[] args) {
        System.out.printf(
                Locale.ROOT,
                "Value codecs: count=%d, original=%d bytes%n",
                BenchmarkDatasets.VALUE_COUNT,
                (long) BenchmarkDatasets.VALUE_COUNT * Double.BYTES);
        System.out.printf(
                Locale.ROOT,
                "%-12s %14s %14s %14s %14s%n",
                "dataset",
                "gorilla bytes",
                "gorilla ratio",
                "alp bytes",
                "alp ratio");

        for (String dataset : BenchmarkDatasets.valueDatasets()) {
            double[] values = BenchmarkDatasets.values(dataset);
            byte[] gorillaBytes = GORILLA_VALUES.encode(values);
            byte[] alpBytes = ALP.encode(values);
            verifyBitExact(dataset + "/gorilla", values, GORILLA_VALUES.decode(gorillaBytes));
            verifyBitExact(dataset + "/alp", values, ALP.decode(alpBytes));

            long originalBytes = (long) values.length * Double.BYTES;
            System.out.printf(
                    Locale.ROOT,
                    "%-12s %14d %14.3f %14d %14.3f%n",
                    dataset,
                    gorillaBytes.length,
                    (double) originalBytes / gorillaBytes.length,
                    alpBytes.length,
                    (double) originalBytes / alpBytes.length);
        }

        System.out.printf(
                Locale.ROOT,
                "%nTimestamps: count=%d, original=%d bytes%n",
                BenchmarkDatasets.TIMESTAMP_COUNT,
                (long) BenchmarkDatasets.TIMESTAMP_COUNT * Long.BYTES);
        System.out.printf(
                Locale.ROOT, "%-12s %14s %14s%n", "dataset", "gorilla bytes", "gorilla ratio");

        long[] timestamps = BenchmarkDatasets.timestamps();
        byte[] timestampBytes = GORILLA_TIMESTAMPS.encode(timestamps);
        verifyBitExact(timestamps, GORILLA_TIMESTAMPS.decode(timestampBytes));
        long originalTimestampBytes = (long) timestamps.length * Long.BYTES;
        System.out.printf(
                Locale.ROOT,
                "%-12s %14d %14.3f%n",
                "timestamps",
                timestampBytes.length,
                (double) originalTimestampBytes / timestampBytes.length);
    }

    private static void verifyBitExact(String label, double[] expected, double[] actual) {
        if (expected.length != actual.length) {
            throw new AssertionError(label + ": length " + actual.length);
        }
        for (int i = 0; i < expected.length; i++) {
            if (Double.doubleToRawLongBits(expected[i]) != Double.doubleToRawLongBits(actual[i])) {
                throw new AssertionError(label + ": mismatch at index " + i);
            }
        }
    }

    private static void verifyBitExact(long[] expected, long[] actual) {
        if (expected.length != actual.length) {
            throw new AssertionError("timestamps: length " + actual.length);
        }
        for (int i = 0; i < expected.length; i++) {
            if (expected[i] != actual[i]) {
                throw new AssertionError("timestamps: mismatch at index " + i);
            }
        }
    }
}
