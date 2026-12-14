package io.github.rupeshkharche.shrink4j.benchmarks;

import io.github.rupeshkharche.shrink4j.gorilla.GorillaTimestampCodec;

import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Level;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.Warmup;

import java.util.concurrent.TimeUnit;

/**
 * Measures encode and decode time for the Gorilla delta-of-delta timestamp codec.
 *
 * <p>Each operation processes the full synthetic timestamp dataset. The reported average time is
 * milliseconds per operation, so throughput in timestamps per second is {@code datasetSize /
 * (millis / 1000)}.
 */
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MILLISECONDS)
@Fork(
        value = 2,
        jvmArgs = {"-Xms1g", "-Xmx1g"})
@Warmup(iterations = 3, time = 1)
@Measurement(iterations = 5, time = 1)
@State(Scope.Benchmark)
public class TimestampCodecBenchmark {

    private final GorillaTimestampCodec codec = new GorillaTimestampCodec();

    private long[] timestamps;
    private byte[] encoded;

    /** Builds the timestamp dataset and its encoded form. */
    @Setup(Level.Trial)
    public void setUp() {
        timestamps = BenchmarkDatasets.timestamps();
        encoded = codec.encode(timestamps);
    }

    /** Encodes the timestamp dataset. */
    @Benchmark
    public byte[] encode() {
        return codec.encode(timestamps);
    }

    /** Decodes the timestamp dataset. */
    @Benchmark
    public long[] decode() {
        return codec.decode(encoded);
    }
}
