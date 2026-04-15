import json
import sys


with open(sys.argv[1], encoding="utf-8") as report_file:
    report = json.load(report_file)

scores = {
    int(result["params"]["inputCharacters"]): result["primaryMetric"]["score"]
    for result in report
    if result["benchmark"].endswith("ChunkingComplexityBenchmark.chunkLargeDocument")
}
required = [1_000_000, 2_000_000, 4_000_000]
missing = [size for size in required if size not in scores]
if missing:
    raise SystemExit(f"Missing JMH measurements for input sizes: {missing}")

ratios = [scores[2_000_000] / scores[1_000_000], scores[4_000_000] / scores[2_000_000]]
if any(ratio > 2.4 for ratio in ratios):
    raise SystemExit(f"Chunking is not near-linear; doubling ratios were {ratios}")

print(f"Chunking linearity gate passed; doubling ratios={ratios}")
