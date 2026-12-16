package com.polyglotmesh.service;

import com.polyglotmesh.api.Models.*;
import com.polyglotmesh.data.MongoData;
import com.polyglotmesh.model.ComparisonLog;
import com.polyglotmesh.repository.ComparisonLogRepository;
import com.polyglotmesh.runtime.PolyglotRunner;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.server.ResponseStatusException;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.Semaphore;
import java.util.function.Supplier;

@Service
public class ComparisonService {
    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(ComparisonService.class);
    private static final int WARMUPS = 2;
    private final PolyglotRunner runner;
    private final MongoData data;
    private final WebClient client = WebClient.builder().build();
    private final ComparisonLogRepository repository;
    private final Environment environment;
    private final Semaphore gate = new Semaphore(1);

    public ComparisonService(PolyglotRunner runner, MongoData data,
                             ComparisonLogRepository repository, Environment environment) {
        this.runner = runner; this.data = data; this.repository = repository; this.environment = environment;
    }

    public ComparisonResponse compare(ComparisonRequest request) {
        if (request == null || request.pricing() == null || request.iterations() < 1 || request.iterations() > 20)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Provide pricing and iterations 1–20");
        int operations = request.operations() == null ? 1 : request.operations();
        if (!BenchmarkWorkload.validOperations(operations))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose 1, 100 or 1000 operations");
        if (!gate.tryAcquire()) throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "A benchmark is already running");
        try { return measure(request, operations); }
        finally { gate.release(); }
    }

    private ComparisonResponse measure(ComparisonRequest request, int operations) {
        PricingRequest p = request.pricing();
        // Snapshot one real MongoDB product before any adapter is timed.
        Map<String, Object> product = data.product(p.productId());
        double unitPrice = ((Number) product.get("price")).doubleValue();
        var workload = BenchmarkWorkload.fromPrice(unitPrice, p.quantity(), p.discountPercent(), operations);
        long expected = BenchmarkWorkload.checksum(workload);
        List<Adapter> adapters = List.of(
            new Adapter("graalvm-python", "direct-python", () -> runner.benchmarkPricing(workload)),
            new Adapter("http-python", "loopback-http-python", () -> http("python", workload)),
            new Adapter("http-java", "loopback-http-java", () -> http("java", workload)));

        boolean equal = true;
        // Rotate adapter order, reducing systematic first/last execution bias.
        for (int i = 0; i < WARMUPS + request.iterations(); i++) {
            for (int j = 0; j < adapters.size(); j++) {
                Adapter adapter = adapters.get((i + j) % adapters.size());
                long start = System.nanoTime();
                BenchmarkWorkload.Sample sample;
                try { sample = adapter.call.get(); }
                catch (RuntimeException ex) {
                    LOG.warn("Benchmark adapter {} failed", adapter.name, ex);
                    throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                        "Benchmark adapter " + adapter.name + " failed or timed out. Check backend logs and retry.", ex);
                }
                double ms = (System.nanoTime() - start) / 1_000_000.0;
                adapter.lastChecksum = sample.checksumCents();
                if (sample.checksumCents() != expected) { adapter.mismatches++; equal = false; }
                if (i == 0) adapter.firstCallMs = ms;
                if (i >= WARMUPS) {
                    adapter.times.add(ms);
                    adapter.workTimes.add(sample.workMs());
                }
            }
        }
        List<TimingStats> metrics = adapters.stream().map(Adapter::stats).toList();
        String id = UUID.randomUUID().toString();
        Instant at = Instant.now();
        var log = new ComparisonLog(id, at, metrics.get(0).averageMs(), metrics.get(2).averageMs(), request.iterations(), equal);
        log.benchmarkVersion = "v2";
        log.httpPythonAverageMs = metrics.get(1).averageMs();
        log.operations = operations;
        log.productId = p.productId();
        log.quantity = p.quantity();
        log.discountPercent = p.discountPercent();
        repository.save(log);
        return new ComparisonResponse(id, Map.of("quote", BenchmarkWorkload.quoteCents(workload, p.quantity()) / 100.0,
            "checksumCents", expected), equal, metrics,
            "One MongoDB snapshot, identical bounded workloads and no artificial delay. Direct vs HTTP Python isolates the extra HTTP path; HTTP Java is a different runtime. Python uses fresh restricted contexts on a shared engine. First call is observed, not a cold JVM start. Work time excludes context setup and HTTP; it includes guest invocation/result conversion.",
            at, WARMUPS, operations, p, unitPrice, expected);
    }

    private BenchmarkWorkload.Sample http(String language, BenchmarkWorkload.Input workload) {
        String port = environment.getProperty("local.server.port", environment.getProperty("server.port", "7071"));
        var response = client.post().uri("http://127.0.0.1:" + port + "/api/benchmark/compute/" + language)
            .bodyValue(workload).retrieve().bodyToMono(BenchmarkWorkload.Sample.class).block(Duration.ofSeconds(40));
        if (response == null) throw new IllegalStateException("Empty benchmark response");
        return response;
    }

    static TimingStats summarize(String name, String kind, List<Double> times, List<Double> workTimes, double first, long lastChecksum, int mismatches) {
        var stats = times.stream().mapToDouble(Double::doubleValue).summaryStatistics();
        var sorted = times.stream().sorted().toList();
        int n = sorted.size();
        double median = (sorted.get((n - 1) / 2) + sorted.get(n / 2)) / 2;
        double p95 = sorted.get((int) Math.ceil(n * 0.95) - 1);
        return new TimingStats(name, kind, stats.getAverage(), stats.getMin(), stats.getMax(), List.copyOf(times),
            median, p95, first, workTimes.stream().mapToDouble(Double::doubleValue).average().orElse(0), List.copyOf(workTimes),
            lastChecksum, mismatches);
    }

    private static final class Adapter {
        final String name, kind;
        final Supplier<BenchmarkWorkload.Sample> call;
        final List<Double> times = new ArrayList<>(), workTimes = new ArrayList<>();
        double firstCallMs;
        long lastChecksum;
        int mismatches;
        Adapter(String name, String kind, Supplier<BenchmarkWorkload.Sample> call) {
            this.name = name; this.kind = kind; this.call = call;
        }
        TimingStats stats() { return summarize(name, kind, times, workTimes, firstCallMs, lastChecksum, mismatches); }
    }

    // Legacy pricing endpoint retained for existing API consumers; not used by the new benchmark.
    public record PricingResult(String productId, double unitPrice, int quantity,
                                double discountPercent, double total, String implementation) {}
}
