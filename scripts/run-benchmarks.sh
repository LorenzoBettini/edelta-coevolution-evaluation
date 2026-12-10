#!/usr/bin/env bash
# Run from any directory. Use smoke and pilot modes to check the benchmark setup.
set -euo pipefail
cd "$(dirname "$0")/.."
mode=${1:-smoke}
case "$mode" in
    smoke) sizes=${MODEL_SIZES:-1000}; opts=(-f 1 -wi 1 -i 1 -w 1s -r 1s) ;;
    pilot) sizes=${MODEL_SIZES:-1000,10000,100000}; opts=(-f 1 -wi 2 -i 3 -w 2s -r 2s) ;;
    full) sizes=${MODEL_SIZES:-1000,10000,100000}; opts=(-f 3 -wi 5 -i 5 -w 5s -r 10s) ;;
    *) echo "Usage: $0 [smoke|pilot|full] [new-results-directory]" >&2; exit 2 ;;
esac
out=${2:-results/$(date -u +%Y%m%dT%H%M%SZ)-$mode}
mkdir -p "$(dirname "$out")"
mkdir "$out" # Never overwrite existing results.
out=$(cd "$out" && pwd)
java_cmd=${JAVA_HOME:+$JAVA_HOME/bin/}java
heap=${BENCHMARK_HEAP:-2g}
jvm_args="-Xms$heap -Xmx$heap -XX:+UseG1GC"
{
    echo "Run type: $mode"
    echo "UTC: $(date -u)"
    echo "Model sizes: $sizes"
    echo "Fork JVM options: $jvm_args"
    "$java_cmd" -version
    mvn -version
    uname -a
    if command -v lscpu >/dev/null; then lscpu; fi
    if command -v free >/dev/null; then free -h; fi
    if [[ $(uname -s) == Darwin ]]; then
        sysctl hw.model hw.memsize hw.ncpu
        sysctl -n machdep.cpu.brand_string 2>/dev/null || true
    fi
    if git rev-parse --is-inside-work-tree >/dev/null 2>&1; then
        git rev-parse HEAD
        git status --short
    fi
} > "$out/environment.txt" 2>&1
mvn -B clean verify 2>&1 | tee "$out/build.log"
mvn -B dependency:tree -DoutputFile="$out/dependencies.txt" 2>&1 | tee "$out/dependencies.log"
cp pom.xml "$out/pom.xml"
common=(-t 1 -bm avgt -tu ms -prof gc -foe true -jvmArgs "$jvm_args" -p "modelSize=$sizes" "${opts[@]}")
for scenario in Successive Grouped; do
    if [[ "$scenario" == Successive ]]; then
        phases=0,1,2,4,8,16
        if [[ "$mode" == smoke ]]; then phases=0,2; fi
    else
        phases=1,2,4,8
        if [[ "$mode" == smoke ]]; then phases=1,8; fi
    fi
    name=$(printf '%s' "$scenario" | tr '[:upper:]' '[:lower:]')
    cmd=("$java_cmd" -jar target/benchmarks.jar "edelta.benchmarks.${scenario}MigrationBenchmark.migrate" "${common[@]}" -p "phases=$phases" -rf json -rff "$out/$name.json")
    printf '%q ' "${cmd[@]}" >> "$out/commands.txt"
    printf '\n' >> "$out/commands.txt"
    "${cmd[@]}" 2>&1 | tee "$out/$name.log"
done
python3 scripts/analyze-results.py "$out"
echo "Completed: $out"
