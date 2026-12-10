# Edelta co-evolution evaluation

A standalone Java/Maven project demonstrating the [Edelta](https://github.com/LorenzoBettini/edelta)
co-evolution runtime for the Eclipse Modeling Framework (EMF).

The project includes:

- **Standalone Java example:** load, evolve, migrate, validate, and save Ecore
  and XMI files using the Edelta runtime and standard EMF APIs, without the
  Edelta DSL, compiler, or Eclipse IDE.
- **Performance benchmarks:** two JMH workloads for measuring the cost of
  successive migration phases and comparing separate and grouped execution
  of independent migration operations.
- **Automated tests:** check model conformance, migration semantics, reference
  preservation, and equivalence of grouped migrations.

## Build and run

Requirements: JDK 21 or later, Maven
3.9.x, access to Maven Central. The POM imports the Edelta BOM and depends on
`edelta.lib` 3.13.0; it uses JMH 1.37 and JUnit Jupiter 6.0.1. There are no Edelta
DSL programs, generated model Java sources, Tycho build, or Eclipse IDE requirements.

```sh
mvn clean verify
java -jar target/benchmarks.jar -l
```

## Standalone Persons example

The example is independent of JMH: its migration logic uses only the Edelta
runtime and standard EMF APIs. Both the example and the benchmarks are packaged
in the same executable JAR for convenience, with JMH as the default entry point.

Run the example from the project root after `mvn clean verify`:

```sh
java -cp target/benchmarks.jar edelta.examples.PersonsMigration \
    src/main/resources/examples/persons target/persons-migrated
```

Open `target/persons-migrated/Persons.ecore` and `Persons.xmi` in the EMF
reflective editors if desired. The program accepts input and output directories
as its two arguments; both contain the same two filenames. It refuses to
write into the input directory or overwrite existing output files. To repeat
it, use a fresh output directory or run `mvn clean verify` again.

The input metamodel contains `PersonList`, which contains `Person` objects
with required string attributes `firstname`, `lastname`, and `age` and an
optional non-containment `friend` reference. The migration exercises graph
copying as well as attribute migration:

1. Rename `Person` to `Individual`. No explicit migration rule is needed;
   the class retains its identity in the evolving metamodel.
2. Merge the name attributes by renaming `firstname` to `fullName`, removing
   `lastname`, and applying `transformAttributeValueRule` using the original
   object's two name values. The name attributes are required in this example.
3. Change `age` from `EString` to `EInt` and parse its value with another
   `transformAttributeValueRule`. Non-integer, overflowing, and negative ages
   are rejected rather than silently replaced.
4. Make `Individual` abstract, introduce `Adult` and `Minor`, and use
   `createInstanceRule` to select the appropriate subclass by age. The callback
   uses `getOriginal(age)` to read the **current** source snapshot, which
   already contains integer ages from step 3.
5. Call `copyModels()` to materialize the final migrated models.

The rename is incorporated in the first explicit rule's migration. There are
three intermediate rule executions, followed by the final copying pass.
The expected model contents are:

| Original person | Original age (string) | Evolved class | `fullName` | Evolved age (integer) | `friend` |
| --- | ---: | --- | --- | ---: | --- |
| Ada Rossi | `"36"` | `Adult` | Ada Rossi | `36` | Ben |
| Ben Verdi | `"17"` | `Minor` | Ben Verdi | `17` | Ada |
| Clara Bianchi | `"18"` | `Adult` | Clara Bianchi | `18` | Ada |

`PersonsMigration.migrate` contains the evolution and migration steps;
`load`, `validate`, `run`, and `main` provide the surrounding file workflow.
Input and output are explicitly validated with EMF's `Diagnostician`. The
program sets the output resource URIs before saving and includes a schema
location in the XMI, so that the saved model can be loaded with its sibling
Ecore file. The example uses one metamodel and one single-root model resource;
it is not a general-purpose command-line migration tool.

`PersonsMigrationTest` checks the actual migrated graph, source preservation,
inheritance and feature types, the age boundary at 18, all reference targets
by identity, byte-for-byte preservation of the input files, and reloading
of the saved resources, including after relocation. It also checks rejection
of invalid ages and attempts to overwrite files. To run just these tests:

```sh
mvn test -Dtest=PersonsMigrationTest
```

The standalone example is not part of the timed JMH workload.

## Running the performance benchmarks

Run a small test of the JMH harness before a full benchmark run:

```sh
java -jar target/benchmarks.jar '.*SuccessiveMigrationBenchmark.*' \
  -p modelSize=1000 -p phases=0,2 -f 1 -wi 1 -i 1 -w 1s -r 1s \
  -prof gc -foe true
java -jar target/benchmarks.jar '.*GroupedMigrationBenchmark.*' \
  -p modelSize=1000 -p phases=1,8 -f 1 -wi 1 -i 1 -w 1s -r 1s \
  -prof gc -foe true
```

The scripts provide a repeatable workflow on Linux/macOS (Bash, Python 3):

```sh
scripts/run-benchmarks.sh smoke
scripts/run-benchmarks.sh pilot
scripts/run-benchmarks.sh full
# Override model sizes or the fixed fork heap if needed:
MODEL_SIZES=1000,10000 BENCHMARK_HEAP=4g scripts/run-benchmarks.sh pilot
# Optional figures; requires matplotlib installed in your Python environment:
python3 scripts/analyze-results.py results/<run-directory> --plots
```

Only optional plot generation by `analyze-results.py` requires matplotlib;
CSV generation uses the Python standard library.

Each invocation creates a new results directory, builds and runs tests, records
JVM/OS/hardware details, resolved dependency tree, POM, commands, logs, raw JMH
JSON and a derived CSV. A full run uses 3 forks, 5 warmup and 5 measurement
iterations (5 seconds per warmup iteration, 10 seconds per measurement
iteration), one thread and a fixed 2 GiB G1 heap by default.
The JMH class defaults are deliberately shorter for manual exploratory runs.
Actual iteration durations can exceed their requested duration when operations
are long. Choose a heap suitable for the largest case and use the same heap
for all compared configurations. Use smoke mode to check execution and pilot mode to assess resource requirements
before running the full suite.

## Benchmark design

The successive migration benchmark varies model size and the number of
intermediate migration boundaries. The grouped migration benchmark compares
different groupings of equivalent co-evolution operations.

### Workload

One dynamic EPackage, one Ecore resource and one XMI model resource, constructed
entirely in memory using standard EMF and public `EdeltaModelManager` resource
creation methods. The `PersonList` root contains N `Person` objects. Each has a
unique string ID, eight initialized EInt attributes and exactly two ordered
non-containment references to the following two persons in a ring (wraparound).
There are no proxies or external objects. The source and target graphs have N+1
EObjects, N containment links, 2N non-containment links and 9N set attribute
values on persons. Size labels denote persons, not total EObjects. The fixed
attribute values are deterministic, nonzero and outside the usual integer cache.
This exercises both containment and deferred cross-reference copying without
changing graph size. It does not evaluate cross-resource graphs or arbitrary
reference density.

### A — SuccessiveMigrationBenchmark

For each of 0, 1, 2, 4, 8, 16 intermediate phases, increment the first integer
attribute by one on every person using `transformAttributeValueRule` and the
correspondence predicate `isRelatedTo`. No metamodel edits are made in A: it is a
controlled, model-only use of the co-evolution API to isolate context advancement.
Every phase consumes the previous phase's values. Finish with `copyModels()`.
Zero phases is the baseline (initialization plus final copy).

### B — GroupedMigrationBenchmark

Rename all eight value attributes (append `New`) and increment each exactly
once. Divide the eight attributes into 1, 2, 4 or 8 equal groups. In each phase,
rename the group's attributes on the evolving metamodel and execute one value
transformation rule. Match the corresponding source EAttributes through an
identity set constructed with `getOriginal` for the *current* source snapshot.
This avoids a group-size-dependent linear search through a list on every
attribute visit. Finish with the same final copy. All configurations have
identical expected metamodels and model contents, including edge order and
identity of referenced target objects; they all perform exactly 8N logical
value transformations. The one-group configuration is the baseline.

| Intermediate phases | Group size (B) | Model-copy passes (A and B) |
| ---: | ---: | ---: |
| 0 | not applicable | 1 |
| 1 | 8 | 3 |
| 2 | 4 | 5 |
| 4 | 2 | 9 |
| 8 | 1 | 17 |
| 16 | not applicable | 33 |

These counts follow from Edelta 3.13.0's implementation: one migration and one
backup model copy per rule invocation plus one final copy (2k+1). The actual
execution also copies Ecores initially and once per intermediate phase and
performs map inversion, resource management and setting-delegate invalidation.
The counts are architectural predictions, not instrumented runtime counters.
A changes the number of value transformations (kN) as well as copying passes;
B holds the logical transformations constant but still measures the full cost
of the different grouping strategies (including predicate evaluation, renames,
and context management), not the private snapshot method in isolation.
Grouping is valid here because the operations are independent; do not generalize
to arbitrary dependent migration rules.

### Timing boundary and controls

Each benchmark operation creates a fresh `EdeltaModelMigrator`, gets the
evolving metamodel, invokes the specified sequence of rules, calls `copyModels`,
and returns the target manager for JMH consumption. Metamodel construction by
the migrator and all intermediate snapshots are included. Input generation is
in `@Setup(Level.Trial)` and excluded from the timed operation. The same source
manager is reused within a trial: it has no unresolved proxies and the tests
check repeated use and logical immutability. It is intentionally a warmed-source
benchmark, not a cold-loading benchmark. It does not retain prior outputs.

No serialization, loading, saving, or explicit validation is timed. INFO logs
are disabled via `log4j.properties` to avoid measuring console I/O. Single-threaded
execution uses separate forks for each parameter combination. No custom GC calls
or per-iteration selection of the fastest measurement. Record any other JVM flags
or environmental factors that affect the results (e.g., CPU governor, power
source, thermal limits, competing processes and container constraints). Use a
quiet machine and a single fixed JVM and heap for comparisons.

### Correctness

`MigrationScenariosTest` checks the generator, all phase-count configurations on
small inputs, a 1,000-person generated graph, cumulative values in A, the exact
same expected graph and Ecore structural equality in B, model and metamodel
validation through `Diagnostician`, containment and all reference targets by
identity, unchanged input and independence of result graphs, and repeated use
of the source manager. The test size is deliberately small for repeated EMF
validation. These assertions are not timed. Run the tests and smoke benchmarks
before collecting measurements.

### Measurements and analysis

- Primary: JMH average time (ms/op), including construction of the migrator.
- Secondary: `gc.alloc.rate.norm` (B/op), cumulative allocation attributed to
  an operation, not peak memory or retained heap size. JMH's GC profiler measures
  allocation at the harness/JVM level; avoid treating it as exact object counts.
- Keep raw per-fork/iteration data; report JMH scores and confidence intervals
  where available. Do not select the minimum run time. Analyze per-size curves
  versus phase count and ratios relative to each workload's baseline.
- The analysis script converts normalized allocation to MiB/op only for plots,
  preserves bytes in CSV and uses JMH's reported score errors for error bars.
  Missing/non-finite error estimates are left blank rather than treated as zero.
- The expected trend is approximately proportional to the copy-pass count for
  constant graph size, not guaranteed linear scaling. EMF list/reference
  operations, object allocation, caches and GC may produce nonlinear behavior.
  The flat containment list in this synthetic graph may itself have size-related
  costs.
- The default matrix has 18 successive and 12 grouped configurations. Use
  pilot mode to check whether the largest workload fits the available resources.

## Project contents

- `edelta.examples.PersonsMigration`: standalone file-based migration example.
- `src/main/resources/examples/persons/`: its Ecore and XMI inputs.
- `PersonsMigrationTest`: conformance, semantic, persistence and input-preservation checks.
- `ModelGenerator`: deterministic dynamic metamodel and model construction.
- `MigrationScenarios`: migration logic independent of JMH.
- `SuccessiveMigrationBenchmark`, `GroupedMigrationBenchmark`: JMH entry points.
- `MigrationScenariosTest`: JUnit semantic and conformance checks.
- `scripts/run-benchmarks.sh`, `scripts/analyze-results.py`: benchmark execution
  and analysis.
- `results/`: local output directory for generated benchmark results.
