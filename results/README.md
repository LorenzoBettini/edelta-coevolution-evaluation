# Results

From the project root, run `scripts/run-benchmarks.sh smoke`,
`scripts/run-benchmarks.sh pilot`, or `scripts/run-benchmarks.sh full` to
create a new results directory. Each run records raw JMH JSON, logs, commands,
environment and dependency information, the Maven POM, and a CSV summary.

The generated run directories are ignored by Git. To regenerate the summary
or produce optional PDF plots, run `python3 scripts/analyze-results.py
results/<run-directory> --plots` from the project root (plots require matplotlib).
