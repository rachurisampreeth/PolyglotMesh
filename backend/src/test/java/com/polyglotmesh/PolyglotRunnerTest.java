package com.polyglotmesh;

import com.polyglotmesh.api.Models.ExecuteRequest;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.AfterAll;
import com.polyglotmesh.runtime.PolyglotRunner;
import org.junit.jupiter.api.Test;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;

class PolyglotRunnerTest {
    static MongoTestData fixture;
    static PolyglotRunner runner;
    @BeforeAll static void start() {
        fixture = new MongoTestData();
        runner = new PolyglotRunner(fixture.seeded(), 30000, 100000, 1024, 16000, 2, 4);
    }
    @AfterAll static void stop() {
        try { if (runner != null) runner.shutdown(); }
        finally { if (fixture != null) fixture.close(); }
    }
    private ExecuteRequest single(String lang, String code) {
        return new ExecuteRequest("single", lang, code, null, null, Map.of());
    }
    @Test void pythonPrint() {
        var out = runner.execute(single("python", "print('Hello')\nresult = 2 + 3"));
        assertEquals("OK", out.status()); assertTrue(out.output().contains("Hello"));
        assertEquals(5.0, Double.parseDouble(String.valueOf(out.result())), 0.01);
    }
    @Test void pythonPrintWithoutResultShowsOnlyOutput() {
        var out = runner.execute(new ExecuteRequest("single", "python",
            "print('Total:', input['price'] * input['quantity'])", null, null,
            Map.of("price", 1500, "quantity", 4)));
        assertEquals("OK", out.status(), out.error());
        assertTrue(out.output().contains("Total: 6000"));
        assertNull(out.result());
        assertNull(out.steps().get(0).result());
    }
    @Test void pythonExplicitFalseResultIsPreserved() {
        var out = runner.execute(single("python", "result = False"));
        assertEquals("OK", out.status(), out.error());
        assertEquals(Boolean.FALSE, out.result());
    }
    @Test void javascriptExpressionResultIsPreserved() {
        var out = runner.execute(single("javascript", "2 + 3"));
        assertEquals("OK", out.status(), out.error());
        assertEquals(5, ((Number) out.result()).intValue());
    }
    @Test void javascriptPrint() {
        var out = runner.execute(single("javascript", "print('Hi JS'); result = 3 * 7;"));
        assertEquals("OK", out.status()); assertEquals(21.0, Double.parseDouble(String.valueOf(out.result())), 0.01);
    }
    @Test void auditWritesBackSameMap() {
        var out = runner.execute(new ExecuteRequest("audit", "python", "", null, null, Map.of()));
        assertEquals("OK", out.status());
        Map<?, ?> result = (Map<?, ?>) out.result();
        assertEquals(1500.0, Double.parseDouble(String.valueOf(result.get("javaReadback"))), 0.01);
    }
    @Test void outputSizeIsCapped() {
        var out = runner.execute(single("python", "print('x' * 5000)"));
        assertEquals("OK", out.status());
        assertTrue(out.output().length() < 1200);
        assertTrue(out.output().contains("[output truncated]"));
    }
    @Test void filesystemIsBlocked() {
        var out = runner.execute(single("python", "open('private.txt', 'w').write('no')"));
        assertNotEquals("OK", out.status());
    }
    @Test void infiniteLoopStops() {
        var out = runner.execute(single("javascript", "while (true) {}"));
        assertTrue(out.status().equals("TIMEOUT") || out.status().equals("SANDBOX_VIOLATION"));
    }
    @Test void normalCodeAfterInfiniteLoopStillWorks() {
        runner.execute(single("javascript", "while (true) {}"));
        assertEquals("OK", runner.execute(single("javascript", "result = 4;")).status());
    }
    @Test void databaseBridgeReadsRealProducts() {
        var out = runner.execute(single("python", "result = len(db.find('products'))"));
        assertEquals("OK", out.status(), out.error());
        assertEquals(3, ((Number) out.result()).intValue());
        var js = runner.execute(single("javascript", "result = db.find('orders').length;"));
        assertEquals("OK", js.status(), js.error());
        assertEquals(2, ((Number) js.result()).intValue());
    }
    @Test void fixedPythonBenchmarkMatchesJavaAndPreservesGuestIsolation() {
        for (int operations : new int[]{1, 100, 1000}) {
            var input = com.polyglotmesh.service.BenchmarkWorkload.fromPrice(1500, 2, 10, operations);
            var measured = runner.benchmarkPricing(input);
            assertEquals(com.polyglotmesh.service.BenchmarkWorkload.checksum(input), measured.checksumCents());
            assertTrue(measured.workMs() >= 0);
        }
        assertEquals("OK", runner.execute(single("python", "result = 42")).status());
    }
    @Test void pipelineDoesJavaPythonJavaScript() {
        var out = runner.execute(new ExecuteRequest("pipeline", null, null, null, null, Map.of("productId", "p2", "quantity", 2, "discountPercent", 10)));
        assertEquals("OK", out.status()); assertEquals(2, out.steps().size());
    }
}
