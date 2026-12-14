package io.github.rupeshkharche.shrink4j.benchmarks;

import io.github.rupeshkharche.shrink4j.alp.AlpCodec;
import io.github.rupeshkharche.shrink4j.gorilla.GorillaValueCodec;

import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Level;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Param;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.Warmup;

import java.util.concurrent.TimeUnit;

/**
 * Measures encode and decode time for the Gorilla XOR and ALP value codecs.
 *
 * <p>Each operation processes a whole dataset. The reported average time is milliseconds per
 * operation, so throughput in values per second is {@code datasetSize / (millis / 1000)}. Both
 * encoded inputs used by the decode benchmarks are produced once during setup.
 */
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MILLISECONDS)
@Fork(
        value = 2,
        jvmArgs = {"-Xms1g", "-Xmx1g"})
@Warmup(iterations = 3, time = 1)
@Measurement(iterations = 5, time = 1)
@State(Scope.Benchmark)
public class ValueCodecBenchmark {

    @Param({"prices", "sensor", "scientific", "random"})
    public String dataset;

    private final GorillaValueCodec gorilla = new GorillaValueCodec();
    private final AlpCodec alp = new AlpCodec();

    private double[] values;
    private byte[] gorillaBytes;
    private byte[] alpBytes;

    /** Builds the dataset and the inputs consumed by the decode benchmarks. */
    @Setup(Level.Trial)
    public void setUp() {
        values = BenchmarkDatasets.values(dataset);
        gorillaBytes = gorilla.encode(values);
        alpBytes = alp.encode(values);
    }

    /** Encodes the dataset with the Gorilla XOR codec. */
    @Benchmark
    public byte[] gorillaEncode() {
        return gorilla.encode(values);
    }

    /** Decodes the dataset with the Gorilla XOR codec. */
    @Benchmark
    public double[] gorillaDecode() {
        return gorilla.decode(gorillaBytes);
    }

    /** Encodes the dataset with the ALP codec. */
    @Benchmark
    public byte[] alpEncode() {
        return alp.encode(values);
    }

    /** Decodes the dataset with the ALP codec. */
    @Benchmark
    public double[] alpDecode() {
        return alp.decode(alpBytes);
    }
}
