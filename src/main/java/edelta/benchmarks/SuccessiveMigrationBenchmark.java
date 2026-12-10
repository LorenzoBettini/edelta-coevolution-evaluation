package edelta.benchmarks;

import java.util.concurrent.TimeUnit;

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
import org.openjdk.jmh.annotations.Threads;
import org.openjdk.jmh.annotations.Warmup;

import edelta.lib.EdeltaModelManager;

@State(Scope.Thread)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MILLISECONDS)
@Warmup(iterations = 3, time = 2)
@Measurement(iterations = 5, time = 2)
@Fork(3)
@Threads(1)
public class SuccessiveMigrationBenchmark {
    @Param({"1000", "10000", "100000"})
    public int modelSize;

    @Param({"0", "1", "2", "4", "8", "16"})
    public int phases;

    private EdeltaModelManager source;

    @Setup(Level.Trial)
    public void setup() {
        source = ModelGenerator.generate(modelSize);
        // Source graph is reused; no proxies or disk loading. The JUnit tests
        // verify repeated use and source preservation. EMF caches may warm up.
    }

    @Benchmark
    public EdeltaModelManager migrate() {
        // New migrator per operation. JMH consumes the returned manager.
        return MigrationScenarios.successive(source, phases);
    }
}
