# Execution Analytics and benchmarking

## Adapter benchmark (v2)

The dashboard uses one actual MongoDB product snapshot and an identical bounded integer-cent workload in all adapters. The current Analytics UI fixes product p2, quantity 2, discount 10% and one operation per iteration. The API supports additional inputs and workloads. The first quote is rounded half-up; the batch checksum sums quotes using quantity + i % 5. This is a fixed computation, not a real order.

- Direct GraalPy: host invokes the fixed Python workload on a fresh restricted context.
- HTTP GraalPy: host sends the identical input to a loopback HTTP endpoint using the same Python runner; this is the transport-overhead comparison.
- HTTP Java: loopback HTTP endpoint executes the equivalent integer-cent Java workload; this compares different runtime paths, not language-independent transport alone.

There is no artificial delay in v2, and all adapters exclude the same MongoDB lookup. The old `/mock/price` endpoint remains for legacy compatibility but is not benchmarked. Each adapter runs twice as warm-up, then 1–20 measured iterations. Order rotates each round. First observed latency is shown separately; it is not an isolated cold start because the engine and HTTP client may already have been used. Every Python call still gets a fresh context; the fixed source is cached on the shared Engine. Prepared work time measures invocation after context initialization and function definition (not a warmed reusable user context). All warm-up and measured checksums must match the expected integer result. Only one dashboard benchmark may run at once. Avoid other executions while benchmarking.

For a demonstration, open Analytics and choose 1–20 iterations. With the original Keyboard price, each quote is INR 2700. The dashboard displays average and minimum time for each adapter, a bar chart and the latest ten matching benchmark summaries. Other benchmark records are retained in H2. The advanced API and `scripts/compare_ten.py` can still exercise other workload sizes. Small sample statistics are descriptive, not production latency guarantees. Never assume a particular adapter must be faster.

## Cold JVM vs Native startup

Cold start: backend process launch until first 200 OK `/api/health`. Build both JAR and native binary for the same commit; ensure port 7071 free, use the same machine, same data config; repeat 3–10 times. `scripts/startup_benchmark.py` writes actual measurements only. Graph from CSV in slides, do not fabricate charts.

## Engine reuse / performance

The runner builds **one Engine per backend** and a **new restricted Context per script**. This reduces engine construction costs while isolating per-request language bindings. Statement-limit instrumentation itself can slow execution. First call may pay large GraalPy initialization cost; inspect per-iteration samples before using average alone.
