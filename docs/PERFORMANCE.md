# Benchmark Plan (Fazal + Shagun + Sampreeth)

## Comparison endpoints

Both paths use **the same pricing formula** and product price from MongoMock:

`total = round(price * quantity * (1 - discountPercent / 100), 2)`.

- Path A: GraalPy in-process fresh Context on a shared Engine.
- Path B: HTTP round-trip to `/mock/price`, Java implementation with configurable 40ms delay.

One warm-up call per adapter is excluded from measured iterations. Actual output records `sampleMs[]`, average, min and max. Because the implementations and overhead differ, and the HTTP mock has artificial delay, **do not infer that GraalVM is natively faster**. Compare numerical result equality separately. Use 10 iterations (original Day 12), record warm-up effect, run order, platform, JDK version, CPU model, loopback connectivity, and memory only if measured.

```bat
python scripts/compare_ten.py
```

## Cold JVM vs Native startup

Cold start: backend process launch until first 200 OK `/api/health`. Build both JAR and native binary for the same commit; ensure port 7071 free, use the same machine, same data config; repeat 3–10 times. `scripts/startup_benchmark.py` writes actual measurements only. Graph from CSV in slides, do not fabricate charts.

## Engine reuse / performance

The runner builds **one Engine per backend** and a **new restricted Context per script**. This reduces engine construction costs while isolating per-request language bindings. Statement-limit instrumentation itself can slow execution. First call may pay large GraalPy initialization cost; inspect per-iteration samples before using average alone.
