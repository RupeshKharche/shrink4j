package io.github.rupeshkharche.shrink4j.benchmarks;

import java.util.SplittableRandom;

/** Deterministic synthetic datasets used by the compression report and JMH benchmarks. */
final class BenchmarkDatasets {

    static final int VALUE_COUNT = 200_000;
    static final int TIMESTAMP_COUNT = 200_000;

    private static final String[] VALUE_DATASETS = {"prices", "sensor", "scientific", "random"};

    private BenchmarkDatasets() {}

    static String[] valueDatasets() {
        return VALUE_DATASETS.clone();
    }

    static double[] values(String dataset) {
        return switch (dataset) {
            case "prices" -> prices();
            case "sensor" -> sensor();
            case "scientific" -> scientific();
            case "random" -> random();
            default -> throw new IllegalArgumentException("unknown dataset: " + dataset);
        };
    }

    /** Two-decimal prices with a trend, a slow seasonal component, and small noise. */
    static double[] prices() {
        SplittableRandom random = new SplittableRandom(0x5052_4943_4553L);
        double[] values = new double[VALUE_COUNT];
        for (int i = 0; i < values.length; i++) {
            long cents =
                    100_000L
                            + i * 2L
                            + Math.round(2_500.0 * StrictMath.sin(i * 0.0002))
                            + random.nextInt(-25, 26);
            values[i] = cents / 100.0;
        }
        return values;
    }

    /** Smooth sensor readings with low-amplitude noise; mantissas are mostly arbitrary. */
    static double[] sensor() {
        SplittableRandom random = new SplittableRandom(0x5345_4E53_4F52L);
        double[] values = new double[VALUE_COUNT];
        for (int i = 0; i < values.length; i++) {
            values[i] =
                    22.0
                            + 6.0 * StrictMath.sin(i * 0.0005)
                            + 0.02 * StrictMath.sin(i * 0.13)
                            + (random.nextDouble() - 0.5) * 0.002;
        }
        return values;
    }

    /** High-precision values with tiny perturbations; ALP should rely heavily on exceptions. */
    static double[] scientific() {
        SplittableRandom random = new SplittableRandom(0x5343_4945_4E54L);
        double[] values = new double[VALUE_COUNT];
        for (int i = 0; i < values.length; i++) {
            values[i] =
                    1.2345678901234567
                            + 1e-9 * StrictMath.sin(i * 0.002)
                            + (random.nextDouble() - 0.5) * 1e-15;
        }
        return values;
    }

    /** Uniform random doubles in {@code [0, 1)}; an incompressible weak case. */
    static double[] random() {
        SplittableRandom random = new SplittableRandom(0x5241_4E44_4F4DL);
        double[] values = new double[VALUE_COUNT];
        for (int i = 0; i < values.length; i++) {
            values[i] = random.nextDouble();
        }
        return values;
    }

    /** Millisecond timestamps with jitter and periodic missing samples. */
    static long[] timestamps() {
        SplittableRandom random = new SplittableRandom(0x5449_4D45_5354L);
        long[] values = new long[TIMESTAMP_COUNT];
        long timestamp = 1_700_000_000_000L;
        for (int i = 0; i < values.length; i++) {
            timestamp += 1_000L + random.nextInt(-40, 41);
            if (i % 5_000 == 0) {
                timestamp += 60_000L;
            }
            values[i] = timestamp;
        }
        return values;
    }
}
