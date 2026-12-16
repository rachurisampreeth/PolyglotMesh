# Runtime Security & Isolation

| Control | Implementation | Important limitation |
|---|---|---|
| File I/O | `IOAccess.NONE` | Test actual GraalPy/JS behavior on the target runtime. |
| Host class access | `allowHostClassLookup(false)` | Guest Proxy objects are intentionally limited to safe operations. |
| Host native/process/thread | `allowNativeAccess(false)`, `allowCreateProcess(false)`, `allowCreateThread(false)` | Does not create an OS sandbox. |
| Java host access | `HostAccess.NONE` | `db.find()` and the HashMap audit use explicit Graal proxy APIs, not general Java reflection. |
| Network | `IOAccess.NONE`, no guest direct network | Java host's comparison HTTP client is separate and authorized. |
| Infinite loops | Future timeout + `context.close(true)` + `ResourceLimits.statementLimit` | Certain blocking host operations can resist cancellation; worker saturation requires monitoring. |
| Output spam | bounded `CappedStream` buffers | Truncates only; it does not enforce a total guest heap budget. |
| Concurrency | 4-worker bounded pool, 16 pending | Prevents unlimited queued scripts; users may still overwhelm the JVM without OS quotas. |
| Code size | ≤16,000 UTF-16 characters | Input JSON size limits should additionally be configured at gateway. |
| Audit log | ID, language, status and timing only | Does not persist guest source or input in H2 by default. |

**Known residual risk:** The `huge_list.py` stress case may exhaust Java process memory. Run it only inside isolated resource-limited environment; the QA helper intentionally **skips** it. This exercise does not claim production-safe multi-tenant code execution.

**Recommended production architecture**: authenticated API, per-request ephemeral container/VM or sandboxed OS process, unprivileged user, readonly mount, no network policy, cgroup CPU/RAM/IO limits, process watchdog, strict H2/data access policy, rate limiting, secretless execution, observability, and independent security review.

Any demonstration of a denied action should validate absence of side effects, not merely an error label.

## MongoDB catalog

Only products/orders and approved scalar fields are exposed through the bounded `db.find()` bridge. Guest scripts cannot obtain the MongoDB client, credentials, arbitrary operators or write operations. MongoDB is bound to loopback for unauthenticated local development only; enable authentication and appropriate access controls before any nonlocal deployment. Host database I/O has driver timeouts and may not be interrupted immediately by guest cancellation.

## Standalone Java runner

Java single-mode execution uses a separate Docker container with a read-only root, bounded tmpfs, no network, no host bind mounts, non-root UID/GID, dropped capabilities, no-new-privileges, and CPU/RAM/PID quotas. The captured console is bounded; the backend forcibly removes its named container after the request, including on timeout, and pauses Java execution if cleanup cannot be confirmed. See [JAVA_RUNTIME.md](JAVA_RUNTIME.md) for details. This is a local-use design; Docker is not an absolute security boundary and the existing GraalVM runtime limitations still apply.

Custom HashMap Audit supports nested maps and arrays. Its shared Java tree is limited to 1,000 combined map entries/array elements, 10 container levels, 1 MiB of compact JSON (conservative UTF-8 accounting), 80-character keys and 16,384-character strings. Each mutation is validated and rolled back if it violates these bounds. Guest collections are converted into detached Java values before insertion; existing nested containers use guarded live proxies. The WebFlux codec buffer is capped at 2 MB to accommodate the audit request envelope. These are data-tree limits, not a cap on arbitrary guest allocations or a production security boundary.
