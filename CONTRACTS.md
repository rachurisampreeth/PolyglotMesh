# PolyglotMesh API Contracts (v1.0)

Base URL: `http://localhost:7071`. JSON request/response, CORS allowed for React on port 7070. Single-mode execution supports Python, JavaScript and standalone Java. Java requires a local Docker Linux engine and the pre-pulled Java 21 runner image.

## Execution / sandbox

`POST /api/execute`:

```json
{"mode":"single","language":"python","code":"print('Hi')\nresult=1+2","input":{"name":"Lab"}}
```

Modes: `single`, `audit` (mutate the **same Java HashMap** from Python), `pipeline` (Java MongoDB product -> GraalPy price -> GraalJS stock validation). In pipeline mode, optional `pythonCode`/`javascriptCode` override the default guest scripts, `input` supplies `productId`, `quantity`, `discountPercent`.

For Java use `"language":"java"` with a complete source file. A top-level type must expose `public static void main(String[] args)` (or varargs). Declaration order is irrelevant; if several types expose main, `Main` takes priority, otherwise an ambiguity error is returned. Optional `input.stdin` is a string (max 16 KiB UTF-8) read via `System.in`; other JSON keys are ignored in Java single mode. Java stdout and stderr share `output`; `result` is null. Compilation and runtime failures use `ERROR` and console diagnostics. Java does not receive the GraalVM `db` or `input` proxies. `GET /api/health` advertises Java support, not Docker readiness.

In single-mode Python, `print()` writes to `output`. The optional `result` field is populated from an explicitly assigned `result` variable; otherwise it is null, not the internal Python module. JavaScript expression results remain supported. Pricing workflows still require their defined result values.

### Interactive workflows (Custom Mode)

The existing `audit`, `pipeline` and `/api/audit` demonstrations remain unchanged in purpose. The existing `POST /api/execute` also accepts:

- `audit-custom`: `input` is a JSON object supporting nested objects and arrays, finite numbers, booleans, null and strings up to 16,384 UTF-16 code units. Keys remain strings of 1–80 UTF-16 code units. Across the entire tree, map entries and array elements together are limited to 1,000, container depth to 10 (root is level 1), and compact JSON size to 1 MiB (conservative UTF-8 accounting). The same bounds apply to guest mutations. Existing nested containers are shared live through guarded proxies; newly assigned guest containers are converted into bounded Java trees, without retaining guest references. Before/after snapshots are independent. `pythonCode` mutates `audit`, the actual request-local Java map. The result includes `before`, `after`, `sameJavaMap`, and `serializedBetweenLanguages`. JSON is used for HTTP input/output, not for transferring the shared map between Java and Python. Failed executions do not publish partial map state.
- `pipeline-custom`: `input` supplies `productId`, `quantity` and `discountPercent`. `pythonCode` reads `input["basePrice"]`, `input["quantity"]`, `input["discountPercent"]` and assigns numeric `result`. Java checks that the price is finite, nonnegative, at most 1e12 and has at most two decimal places; unlike Demo Mode, it does not require the original discount formula. `javascriptCode` reads `input.stock`, `input.quantity`, `input.finalPrice` and assigns boolean `result`. Java independently checks stock, so `approved` requires both the guest rule and sufficient stock. A rejected purchase is a successful execution with `approved: false`. The four execution steps are Java lookup, Python, Java price check and JavaScript (later steps are skipped after failure).

Both modes reuse the existing restricted guest contexts, code/output/statement/time limits and execution logging. The per-guest timeout applies separately to Python and JavaScript. No actual purchase or database write occurs. Custom modes are intended only for the local runtime, not arbitrary public users.

Response fields:

```json
{
 "id":"<uuid>","status":"OK","mode":"single","language":"python",
 "output":"Hi\n","result":3,"error":"","stack":[],
 "steps":[{"language":"python","status":"OK","result":3,"elapsedMs":10}],
 "elapsedMs":15,"timestamp":"<UTC instant>"
}
```

Statuses (uppercase): `OK`, `ERROR`, `TIMEOUT`, `SANDBOX_VIOLATION`. The sandbox may classify some restricted operations as `ERROR` when a guest runtime raises its own permission-related exception; **blocked execution**, not a particular label, is the primary security assertion. `TIMEOUT` also covers statement-limit exhaustion. `input` and `db` are limited guest proxies, not unrestricted Java host objects. `db.find('products')`/`db.find('orders')` reads the approved MongoDB collections.

`POST /api/audit` runs the HashMap audit and logs the result (alias for `/api/execute` with `mode=audit`).

`GET /api/health` -> `{ "status":"UP",... }`.

`GET /api/templates` -> list of `{id,title,language,code}`.

## History / metrics

`GET /api/history?limit=20` -> recent execution log array (H2-backed).

`GET /api/metrics` -> `{sampleSize,successes,failures,successRate,averageMs,recent,sample}` from last 100 executions; `recent` is limited to 12, `sample` contains all included records.

`GET /api/metrics/history` -> last 100 persisted comparison results.

`POST /api/compare-metrics` (v2):

```json
{"pricing":{"productId":"p2","quantity":2,"discountPercent":10},"iterations":10,"operations":100}
```

`iterations` is 1–20; `operations` is 1, 100 or 1000 (default 1). The product price is snapshotted from MongoDB before timing. Price must be between 0 and 1,000,000, with at most two decimal places; discount also uses at most two decimal places. The benchmark computes a fixed checksum of independently rounded quotes with quantities `quantity + i % 5` using integer cents in both languages. This is computational benchmarking, not a purchase or inventory check.

Returns `{id,result:{quote,checksumCents},equalResults,metrics,caveat,timestamp,warmups,operations,pricing,unitPrice,expectedChecksumCents}`. Each adapter (`graalvm-python`, `http-python`, `http-java`) provides `measurementType`, `averageMs`, `minMs`, `maxMs`, `sampleMs`, `medianMs`, `p95Ms`, `firstCallMs`, `workAverageMs`, `workSampleMs`, `lastChecksumCents` and `mismatches`. Two warm-up calls per adapter are excluded from statistics but included in correctness checks. First-call time is observed, not an isolated process cold-start measurement. Work timing excludes context setup and HTTP. Python uses fresh contexts and a shared Engine with a cached fixed source. History retains old rows; new rows contain `benchmarkVersion: "v2"`, workload, inputs and the HTTP Python mean in addition to previous summary fields. Legacy and v2 results are not directly comparable.

`POST /api/benchmark/compute/{language}` is the bounded loopback compute endpoint for `python` or `java`. Body `{priceCents,quantity,discountBps,operations}`, response `{checksumCents,workMs}`. No arbitrary scripts or database access are accepted. This endpoint uses no artificial delay.

`POST /mock/price` is retained for legacy clients, but is no longer used in Analytics. It takes a bare pricing request and responds `{productId,unitPrice,quantity,discountPercent,total,implementation}`; its artificial delay defaults to 40ms.

## Data (read-only)

`GET /api/data/collections` -> `["products","orders"]` in unspecified order.

`GET /api/data/products`, `GET /api/data/orders` -> persisted MongoDB JSON documents (up to 1,000 per query).

`POST /api/data/query`: `{ "collection":"products", "filter":{"id":"p2"} }` -> matching list. At most three exact scalar filters on known fields; unknown collection or invalid filter -> HTTP 400. Database unavailable -> HTTP 503. MongoDB `_id` is exposed as `id`; only approved fields are returned.

## Snippet CRUD (H2)

`GET /api/snippets` -> snippets ordered newest first.

`POST /api/snippets` -> HTTP 201 with `{id,title,language,code,version,updatedAt}`. Body `{ "title":"Greeting", "language":"python", "code":"print(1)" }`.

`PUT /api/snippets/{id}` -> updated object, requires `expectedVersion` equal to stored version. Mismatch -> HTTP 409, missing -> HTTP 404.

`DELETE /api/snippets/{id}` -> HTTP 204, missing -> HTTP 404.

Errors: input validation -> HTTP 400 `{error:"..."}`; other server errors -> HTTP 500 with generic message; guest code errors are encoded in a **HTTP 200** execution response with `status` and guest stack to avoid crashing UI.

## Resource defaults

`EXECUTION_TIMEOUT_MS=30000`, `STATEMENT_LIMIT=100000`, `OUTPUT_LIMIT=32768`, `CODE_LIMIT=16000`, `MAX_WORKERS=4`, `MAX_QUEUE=16`. Restricted Java host lookup, filesystem, subprocesses, OS threads, native access, and host access. **A JVM context is not a production isolation boundary**; see SECURITY.md.
