package com.polyglotmesh.runtime;

import com.polyglotmesh.api.Models.*;
import com.polyglotmesh.data.GuestValues;
import com.polyglotmesh.data.MongoData;
import com.polyglotmesh.service.PricingMath;
import com.polyglotmesh.service.BenchmarkWorkload;
import java.util.concurrent.atomic.AtomicLong;
import jakarta.annotation.PreDestroy;
import org.graalvm.polyglot.*;
import org.graalvm.polyglot.io.IOAccess;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;

/** Restricted runtime: additional OS/container isolation is required for untrusted public workloads. */
@Service
public class PolyglotRunner {
    private static final java.util.function.Predicate<Source> COUNT_ALL = source -> true;
    private static final Source BENCHMARK_SOURCE = Source.newBuilder("python", BenchmarkWorkload.PYTHON, "benchmark-pricing.py").cached(true).buildLiteral();
    private final Engine engine;
    private final ThreadPoolExecutor pool;
    private final MongoData db;
    private final JavaSandbox javaSandbox = new JavaSandbox();
    private final int timeoutMs, outputLimit, codeLimit;
    private final long statementLimit;

    public PolyglotRunner(MongoData db,
            @org.springframework.beans.factory.annotation.Value("${mesh.timeout-ms:10000}") int timeoutMs,
            @org.springframework.beans.factory.annotation.Value("${mesh.statement-limit:100000}") long statementLimit,
            @org.springframework.beans.factory.annotation.Value("${mesh.output-limit:32768}") int outputLimit,
            @org.springframework.beans.factory.annotation.Value("${mesh.code-limit:16000}") int codeLimit,
            @org.springframework.beans.factory.annotation.Value("${mesh.max-workers:4}") int maxWorkers,
            @org.springframework.beans.factory.annotation.Value("${mesh.max-queue:16}") int maxQueue) {
        this.db = db;
        this.timeoutMs = timeoutMs;
        this.statementLimit = statementLimit;
        this.outputLimit = outputLimit;
        this.codeLimit = codeLimit;
        this.engine = Engine.newBuilder("python", "js").build();
        this.pool = new ThreadPoolExecutor(maxWorkers, maxWorkers, 0L, TimeUnit.MILLISECONDS,
            new ArrayBlockingQueue<>(maxQueue), r -> {
                Thread t = new Thread(r, "polyglot-guest");
                t.setDaemon(true);
                return t;
            }, new ThreadPoolExecutor.AbortPolicy());
    }

    public ExecuteResponse execute(ExecuteRequest request) {
        if (request == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Missing request");
        String mode = request.mode() == null ? "single" : request.mode().trim().toLowerCase(Locale.ROOT);
        long start = System.nanoTime();
        List<ExecutionStep> steps = new ArrayList<>();
        Evaluation evaluation;
        String language = request.language() == null ? "python" : request.language().trim().toLowerCase(Locale.ROOT);
        if (!List.of("single", "audit", "pipeline", "audit-custom", "pipeline-custom").contains(mode))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "mode must be single, audit, pipeline, audit-custom or pipeline-custom");
        if (mode.equals("single")) {
            if (!List.of("python", "javascript", "js", "java").contains(language))
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "language must be python, javascript or java");
            requireCode(request.code());
            if (language.equals("java")) {
                Object stdin = request.input() == null ? "" : request.input().getOrDefault("stdin", "");
                if (!(stdin instanceof String text))
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Java input.stdin must be a string");
                long javaStart = System.nanoTime();
                JavaSandbox.Outcome result = javaSandbox.execute(request.code(), text, outputLimit);
                evaluation = new Evaluation(result.status(), result.output(), null, result.error(), List.of(), elapsed(javaStart));
            } else {
                evaluation = run(language.equals("python") ? "python" : "js", request.code(), request.input(), false, null);
            }
            steps.add(new ExecutionStep(language, evaluation.status(), evaluation.result(), evaluation.elapsedMs()));
        } else if (mode.equals("audit-custom")) {
            requireCode(request.pythonCode());
            Map<String, Object> audit = AuditMapProxy.validatedCopy(request.input());
            Map<String, Object> before = AuditMapProxy.snapshot(audit);
            evaluation = run("python", request.pythonCode(), Map.of(), true, audit);
            if ("OK".equals(evaluation.status())) {
                evaluation = evaluation.withResult(Map.of("before", before, "after", AuditMapProxy.snapshot(audit),
                    "sameJavaMap", true, "serializedBetweenLanguages", false));
            }
            language = "python";
            steps.add(new ExecutionStep("python", evaluation.status(), evaluation.result(), evaluation.elapsedMs()));
        } else if (mode.equals("audit")) {
            Map<String, Object> audit = new LinkedHashMap<>();
            audit.put("price", 1000);
            evaluation = run("python", "audit['price'] = audit['price'] + 500\nresult = audit['price']",
                Map.of(), false, audit);
            // Read back the identical Java Map instance without JSON conversion.
            if ("OK".equals(evaluation.status())) {
                Map<String, Object> answer = Map.of("original", 1000, "javaReadback", audit.get("price"),
                    "sameJavaMap", true, "serializedBetweenLanguages", false);
                evaluation = evaluation.withResult(answer);
            }
            steps.add(new ExecutionStep("python", evaluation.status(), evaluation.result(), evaluation.elapsedMs()));
        } else {
            boolean custom = mode.equals("pipeline-custom");
            if (custom) {
                requireCode(request.pythonCode());
                requireCode(request.javascriptCode());
            }
            long lookupStart = System.nanoTime();
            Map<String, Object> input = request.input() == null ? Map.of() : request.input();
            String productId = String.valueOf(input.getOrDefault("productId", "p2"));
            Map<String, Object> product;
            try { product = db.product(productId); }
            catch (IllegalArgumentException ex) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST, ex.getMessage()); }
            int quantity = requiredInt(input.getOrDefault("quantity", 2));
            double discount = requiredDouble(input.getOrDefault("discountPercent", 10));
            if (quantity < 1 || quantity > 10000 || !Double.isFinite(discount) || discount < 0 || discount > 100)
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid quantity or discountPercent");
            double basePrice = ((Number) product.get("price")).doubleValue();
            if (custom) steps.add(new ExecutionStep("java-data", "OK", product, elapsed(lookupStart)));
            // Java pulls data, Python performs pricing, Java validates numeric result, JS validates stock.
            String python = request.pythonCode() == null || request.pythonCode().isBlank()
                ? "result = round(" + basePrice + " * " + quantity + " * (1 - " + discount + " / 100), 2)"
                : request.pythonCode();
            requireCode(python);
            Evaluation py = run("python", python, Map.of("basePrice", basePrice, "quantity", quantity,
                "discountPercent", discount), custom, null);
            Object stepPrice = py.result() instanceof Number n && !Double.isFinite(n.doubleValue()) ? null : py.result();
            steps.add(new ExecutionStep("python", py.status(), stepPrice, py.elapsedMs()));
            if (!"OK".equals(py.status())) evaluation = py;
            else {
                double expected = PricingMath.calculate(basePrice, quantity, discount);
                // Demo checks the original business formula; custom mode accepts bounded, cent-precision prices.
                long validationStart = System.nanoTime();
                double fromPython;
                try { fromPython = Double.parseDouble(String.valueOf(py.result())); }
                catch (NumberFormatException ex) { fromPython = Double.NaN; }
                boolean validPrice = Double.isFinite(fromPython) && fromPython >= 0
                    && (custom ? py.result() instanceof Number && fromPython <= 1_000_000_000_000d
                               && java.math.BigDecimal.valueOf(fromPython).stripTrailingZeros().scale() <= 2
                               : Math.abs(expected - fromPython) <= 0.011);
                if (custom) steps.add(new ExecutionStep("java-price-check", validPrice ? "OK" : "ERROR",
                    validPrice ? fromPython : null, elapsed(validationStart)));
                if (!validPrice) {
                    String message = custom ? "Python result must be a finite numeric price between 0 and 1e12, with at most two decimal places"
                        : "Python price failed Java validation";
                    evaluation = new Evaluation("ERROR", py.output(), null, message, List.of(), py.elapsedMs());
                } else {
                    String javascript = request.javascriptCode() == null || request.javascriptCode().isBlank()
                        ? "result = (" + quantity + " <= " + product.get("stock") + ") && (" + fromPython + " >= 0);"
                        : request.javascriptCode();
                    requireCode(javascript);
                    Evaluation js = run("js", javascript, Map.of("stock", product.get("stock"), "quantity", quantity,
                        "finalPrice", fromPython), custom, null);
                    if ("OK".equals(js.status()) && (custom ? !(js.result() instanceof Boolean) : js.result() == null)) {
                        js = new Evaluation("ERROR", js.output(), null, "JavaScript must assign boolean 'result'", List.of(), js.elapsedMs());
                    }
                    steps.add(new ExecutionStep("javascript", js.status(), js.result(), js.elapsedMs()));
                    evaluation = "OK".equals(js.status())
                        ? new Evaluation("OK", py.output() + js.output(),
                            (custom ? Map.of("product", product, "price", fromPython, "javascriptValid", js.result(),
                                "stockAvailable", quantity <= ((Number) product.get("stock")).intValue(),
                                "approved", Boolean.TRUE.equals(js.result()) && quantity <= ((Number) product.get("stock")).intValue(),
                                "priceValidation", "numeric-range-and-precision")
                                : Map.of("product", product, "price", fromPython, "javascriptValid", js.result())), "", List.of(),
                            py.elapsedMs() + js.elapsedMs())
                        : new Evaluation(js.status(), py.output() + js.output(), js.result(), js.error(), js.stack(),
                            py.elapsedMs() + js.elapsedMs());
                }
            }
            language = "python+javascript";
        }
        return new ExecuteResponse(UUID.randomUUID().toString(), evaluation.status(), mode, language,
            evaluation.output(), evaluation.result(), evaluation.error(), evaluation.stack(), List.copyOf(steps),
            TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start), Instant.now());
    }

    public double priceInPython(double price, int quantity, double discount) {
        String code = "result = round(" + price + " * " + quantity + " * (1 - " + discount + " / 100), 2)";
        Evaluation outcome = run("python", code, Map.of(), false, null);
        if (!"OK".equals(outcome.status())) throw new IllegalStateException("Python pricing: " + outcome.error());
        return Double.parseDouble(String.valueOf(outcome.result()));
    }

    /** Only the fixed benchmark function uses this path. Every call owns a fresh restricted context. */
    public BenchmarkWorkload.Sample benchmarkPricing(BenchmarkWorkload.Input input) {
        AtomicLong workNanos = new AtomicLong();
        Evaluation outcome = run("python", BenchmarkWorkload.PYTHON, Map.of(), false, null, input, workNanos);
        if (!"OK".equals(outcome.status()) || !(outcome.result() instanceof Number number))
            throw new IllegalStateException("Python benchmark: " + outcome.error());
        return new BenchmarkWorkload.Sample(number.longValue(), workNanos.get() / 1_000_000.0);
    }

    private void requireCode(String code) {
        if (code == null || code.isBlank() || code.length() > codeLimit)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Code must have 1–" + codeLimit + " characters");
    }
    private static int requiredInt(Object obj) {
        try { return Integer.parseInt(String.valueOf(obj)); }
        catch (NumberFormatException e) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid quantity"); }
    }
    private static double requiredDouble(Object obj) {
        try { return Double.parseDouble(String.valueOf(obj)); }
        catch (NumberFormatException e) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid discount"); }
    }

    private Evaluation run(String language, String code, Map<String, Object> input,
                           boolean customInterop, Map<String, Object> auditMap) {
        return run(language, code, input, customInterop, auditMap, null, null);
    }

    private Evaluation run(String language, String code, Map<String, Object> input,
                           boolean customInterop, Map<String, Object> auditMap,
                           BenchmarkWorkload.Input benchmark, AtomicLong workNanos) {
        long start = System.nanoTime();
        AtomicReference<Context> running = new AtomicReference<>();
        CappedStream stdout = new CappedStream(outputLimit);
        CappedStream stderr = new CappedStream(outputLimit);
        Future<Evaluation> job;
        try {
            job = pool.submit(() -> {
                try {
                    ResourceLimits limits = ResourceLimits.newBuilder()
                        .statementLimit(statementLimit, COUNT_ALL).build();
                    try (Context context = Context.newBuilder(language)
                        .engine(engine)
                        .allowHostAccess(HostAccess.NONE)
                        .allowHostClassLookup(s -> false)
                        .allowIO(IOAccess.NONE)
                        .allowCreateThread(false)
                        .allowNativeAccess(false)
                        .allowCreateProcess(false)
                        .allowEnvironmentAccess(EnvironmentAccess.NONE)
                        .allowPolyglotAccess(PolyglotAccess.NONE)
                        .resourceLimits(limits)
                        .out(stdout)
                        .err(stderr)
                        .build()) {
                        running.set(context);
                        Value bindings = context.getBindings(language);
                        if (benchmark != null) {
                            // No database proxy or user-controlled source is exposed to the benchmark.
                            context.eval(BENCHMARK_SOURCE);
                            Value function = bindings.getMember("mesh_quote");
                            long workStart = System.nanoTime();
                            Value value = function.execute(benchmark.priceCents(), benchmark.quantity(),
                                benchmark.discountBps(), benchmark.operations());
                            long checksum = value.asLong();
                            workNanos.set(System.nanoTime() - workStart);
                            return new Evaluation("OK", "", checksum, "", List.of(), elapsed(start));
                        }

                        // Custom JavaScript receives a property-style proxy, never a host object.
                        bindings.putMember("input", customInterop && language.equals("js")
                            ? org.graalvm.polyglot.proxy.ProxyObject.fromMap(new LinkedHashMap<>(input))
                            : GuestValues.wrap(input == null ? Map.of() : input));
                        bindings.putMember("db", db.guestProxy());
                        if (auditMap != null) bindings.putMember("audit", customInterop
                            ? new AuditMapProxy(auditMap) : org.graalvm.polyglot.proxy.ProxyHashMap.from((Map) auditMap));
                        Value evaluated = context.eval(language, code);

// Python script evaluation returns an internal module, not a user result.
Value result = bindings.hasMember("result")
        ? bindings.getMember("result")
        : (customInterop || language.equals("python")) ? null : evaluated;

// Convert guest values before closing the context.
if (auditMap != null && !customInterop) {
    auditMap.replaceAll((key, value) ->
        value instanceof Value guestValue
            ? unwrap(guestValue)
            : value
    );
}

Object javaResult = customInterop && auditMap != null ? null : unwrap(result);

return new Evaluation(
    "OK",
    stdout.text(),
    javaResult,
    "",
    List.of(),
    elapsed(start)
);
                    }
                } catch (PolyglotException ex) {
                    String message = safeMessage(ex.getMessage());
                    String status = ex.isCancelled() || ex.isResourceExhausted() ? "TIMEOUT" :
                        looksLikePermissionFailure(message) ? "SANDBOX_VIOLATION" : "ERROR";
                    List<String> stack = new ArrayList<>();
                    for (PolyglotException.StackFrame f : ex.getPolyglotStackTrace()) {
                        if (f.isGuestFrame() && stack.size() < 12) stack.add(safeMessage(f.toString()));
                    }
                    if (stack.isEmpty()) stack.add(message);
                    return new Evaluation(status, stdout.text(), null, message, List.copyOf(stack), elapsed(start));
                } catch (Exception ex) {
                    return new Evaluation("ERROR", stdout.text(), null, safeMessage(ex.getMessage()), List.of("Execution failed"), elapsed(start));
                } finally { running.set(null); }
            });
        } catch (RejectedExecutionException ex) {
            return new Evaluation("ERROR", "", null, "Too many concurrent executions; retry shortly", List.of(), elapsed(start));
        }
        try {
            return job.get(timeoutMs, TimeUnit.MILLISECONDS);
        } catch (TimeoutException ex) {
            Context active = running.get();
            if (active != null) try { active.close(true); } catch (Exception ignoredCloseError) { }
            job.cancel(true);
            return new Evaluation("TIMEOUT", stdout.text(), null,
                "Execution exceeded " + timeoutMs + " ms", List.of("Guest execution stopped"), elapsed(start));
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            job.cancel(true);
            return new Evaluation("ERROR", stdout.text(), null, "Request interrupted", List.of(), elapsed(start));
        } catch (ExecutionException ex) {
            return new Evaluation("ERROR", stdout.text(), null, safeMessage(ex.getMessage()), List.of(), elapsed(start));
        }
    }

    private static Object unwrap(Value value) {
        if (value == null || value.isNull()) return null;
        if (value.isBoolean()) return value.asBoolean();
        if (value.isString()) return value.asString();
        if (value.isNumber()) return value.fitsInLong() ? (Object) value.asLong() : value.asDouble();
        return safeMessage(value.toString());
    }
    private static long elapsed(long start) { return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start); }
    private static boolean looksLikePermissionFailure(String message) {
        String m = message.toLowerCase(Locale.ROOT);
        return m.contains("not allowed") || m.contains("access is not") || m.contains("permission") ||
            m.contains("not permitted") || m.contains("not supported") || m.contains("file access") ||
            m.contains("host access") || m.contains("polyglot access") || m.contains("denied");
    }
    private static String safeMessage(String message) {
        if (message == null) return "Guest execution failed";
        String normalized = message.replaceAll("[\\r\\n]+", " ");
        return normalized.substring(0, Math.min(500, normalized.length()));
    }
    private record Evaluation(String status, String output, Object result, String error,
                              List<String> stack, long elapsedMs) {
        Evaluation withResult(Object replacement) { return new Evaluation(status, output, replacement, error, stack, elapsedMs); }
    }
    private static final class CappedStream extends OutputStream {
        private final int limit;
        private final ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        private boolean truncated;
        CappedStream(int limit) { this.limit = Math.max(128, limit); }
        @Override public synchronized void write(int b) {
            if (buffer.size() < limit) buffer.write(b);
            else truncated = true;
        }
        @Override public synchronized void write(byte[] b, int off, int len) {
            int room = Math.max(0, limit - buffer.size());
            buffer.write(b, off, Math.min(room, len));
            if (len > room) truncated = true;
        }
        synchronized String text() {
            return buffer.toString(StandardCharsets.UTF_8) + (truncated ? "\n[output truncated]" : "");
        }
    }
    @PreDestroy public void shutdown() {
        pool.shutdownNow();
        engine.close();
    }
}
