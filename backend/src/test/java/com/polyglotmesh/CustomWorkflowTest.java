package com.polyglotmesh;

import java.util.Map;
import java.util.List;
import java.util.LinkedHashMap;
import com.polyglotmesh.api.Models.ExecuteRequest;
import com.polyglotmesh.api.Models.ExecuteResponse;
import com.polyglotmesh.runtime.PolyglotRunner;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;

class CustomWorkflowTest {
    private static PolyglotRunner runner;
    private static MongoTestData fixture;
    @BeforeAll static void setup() {
        fixture = new MongoTestData();
        runner = new PolyglotRunner(fixture.seeded(), 30000, 100000, 32768, 16000, 2, 4);
    }
    @AfterAll static void cleanup() {
        try { if (runner != null) runner.shutdown(); }
        finally { if (fixture != null) fixture.close(); }
    }

    private ExecuteResponse audit(Map<String, Object> input, String python) {
        return runner.execute(new ExecuteRequest("audit-custom", "python", null, python, null, input));
    }
    private ExecuteResponse pipeline(int quantity, String python, String js) {
        return runner.execute(new ExecuteRequest("pipeline-custom", null, null, python, js,
            Map.of("productId", "p2", "quantity", quantity, "discountPercent", 10)));
    }
    private Map<?, ?> result(ExecuteResponse response) {
        assertEquals("OK", response.status(), response.error());
        return assertInstanceOf(Map.class, response.result());
    }
    @Test void originalAuditStillWorks() {
        var r = result(runner.execute(new ExecuteRequest("audit", "python", null, null, null, Map.of())));
        assertEquals(1500, ((Number) r.get("javaReadback")).intValue());
    }
    @Test void originalPipelineStillWorks() {
        var r = result(runner.execute(new ExecuteRequest("pipeline", null, null, null, null, Map.of())));
        assertEquals(2700.0, ((Number) r.get("price")).doubleValue());
        assertEquals(true, r.get("javascriptValid"));
    }
    @Test void auditUpdatesAddsAndRemovesActualMapEntries() {
        var r = result(audit(Map.of("price", 1500, "quantity", 4, "discount", 10),
            "audit['total'] = audit['price'] * audit['quantity']\naudit['payable'] = round(audit['total'] * (1 - audit['discount'] / 100), 2)\ndel audit['discount']"));
        var before = (Map<?, ?>) r.get("before");
        var after = (Map<?, ?>) r.get("after");
        assertEquals(10, ((Number) before.get("discount")).intValue());
        assertFalse(before.containsKey("total"));
        assertFalse(after.containsKey("discount"));
        assertEquals(5400.0, ((Number) after.get("payable")).doubleValue());
        assertEquals(true, r.get("sameJavaMap"));
        assertEquals(false, r.get("serializedBetweenLanguages"));
    }
    @Test void auditMutatesSharedNestedMapsAndArraysWithoutChangingBefore() {
        var r = result(audit(Map.of("products", List.of(Map.of("name", "Laptop", "stock", 20)),
            "customer", Map.of("city", "Hyderabad")), """
            audit['products'][0]['stock'] -= 5
            audit['customer']['city'] = 'Pune'
            audit['products'][0]['available'] = True
            audit['products'][0]['name'] = 'Notebook'
            audit['tags'] = ['sale', 'electronics']
            audit['tags'][1] = 'computers'
            audit['summary'] = {'sold': 5, 'flags': [True, None]}
            """));
        var before = (Map<?, ?>) r.get("before");
        var after = (Map<?, ?>) r.get("after");
        var oldProduct = (Map<?, ?>) ((List<?>) before.get("products")).get(0);
        var newProduct = (Map<?, ?>) ((List<?>) after.get("products")).get(0);
        assertEquals(20, ((Number) oldProduct.get("stock")).intValue());
        assertEquals("Laptop", oldProduct.get("name"));
        assertEquals(15, ((Number) newProduct.get("stock")).intValue());
        assertEquals("Notebook", newProduct.get("name"));
        assertEquals(true, newProduct.get("available"));
        assertEquals("Hyderabad", ((Map<?, ?>) before.get("customer")).get("city"));
        assertEquals("Pune", ((Map<?, ?>) after.get("customer")).get("city"));
        assertEquals(List.of("sale", "computers"), after.get("tags"));
        assertNull(((List<?>) ((Map<?, ?>) after.get("summary")).get("flags")).get(1));
        assertEquals(true, r.get("sameJavaMap"));
        assertEquals(false, r.get("serializedBetweenLanguages"));
    }
    @Test void auditAcceptsExpandedEntryAndStringLimits() {
        Map<String, Object> input = new LinkedHashMap<>();
        for (int i = 0; i < 1000; i++) input.put("k" + i, i);
        var r = result(audit(input, "audit['k0'] = 'x' * 16384"));
        assertEquals(1000, ((Map<?, ?>) r.get("after")).size());
        assertEquals(16384, ((String) ((Map<?, ?>) r.get("after")).get("k0")).length());
    }
    @Test void auditRejectsUnsupportedGuestValuesAndCycles() {
        assertNotEquals("OK", audit(Map.of(), "audit['x'] = lambda: 1").status());
        assertNotEquals("OK", audit(Map.of(), "x = []; x.append(x); audit['x'] = x").status());
        assertNotEquals("OK", audit(Map.of(), "audit['x'] = {1: 'invalid key'}").status());
    }
    @Test void auditRejectsOversizedMapAndNestedGrowth() {
        assertNotEquals("OK", audit(Map.of(), "for i in range(1001):\n    audit[str(i)] = i").status());
        assertNotEquals("OK", audit(Map.of("x", Map.of()), "audit['x']['items'] = [0] * 1000").status());
        assertNotEquals("OK", audit(Map.of(), "audit['x'] = 'x' * 16385").status());
        assertNotEquals("OK", audit(Map.of(), "audit['x'] = ['x' * 16384] * 65").status());
        var error = audit(Map.of("x", 1), "audit['x'] = 2; audit['y'] = 'x' * 16385");
        assertNotEquals("OK", error.status());
        assertNull(error.result());
    }
    @Test void auditRejectsInputBeyondAggregateLimits() {
        assertThrows(ResponseStatusException.class, () -> audit(Map.of("x", java.util.Collections.nCopies(1000, 1)), "pass"));
        assertThrows(ResponseStatusException.class, () -> audit(Map.of("x", java.util.Collections.nCopies(65, "x".repeat(16384))), "pass"));
        Object nested = 1;
        for (int i = 0; i < 10; i++) nested = Map.of("x", nested);
        Map<String, Object> tooDeep = Map.of("x", nested);
        assertThrows(ResponseStatusException.class, () -> audit(tooDeep, "pass"));
        assertNotEquals("OK", audit(Map.of(), "x = 0\nfor i in range(10):\n    x = [x]\naudit['x'] = x").status());
    }
    @Test void customPriceFormulaCanDifferFromDemo() {
        var response = pipeline(2, "result = round(input['basePrice'] * input['quantity'] * 0.8, 2)",
            "result = input.quantity <= input.stock && input.finalPrice < 2500;");
        var r = result(response);
        assertEquals(2400.0, ((Number) r.get("price")).doubleValue());
        assertEquals(true, r.get("approved"));
        assertEquals(4, response.steps().size());
    }
    @Test void stockGuardCannotBeOverriddenByCustomJavascript() {
        var r = result(pipeline(31, "result = 100", "result = true;"));
        assertEquals(true, r.get("javascriptValid"));
        assertEquals(false, r.get("stockAvailable"));
        assertEquals(false, r.get("approved"));
    }
    @Test void rejectsInvalidPriceAndStopsBeforeJavascript() {
        for (String script : new String[]{"result = -1", "result = float('nan')", "result = '12'", "result = 12.345", "print('no result')"}) {
            var r = pipeline(2, script, "result = true;");
            assertEquals("ERROR", r.status());
            assertTrue(r.steps().stream().noneMatch(s -> s.language().equals("javascript")));
        }
    }
    @Test void javascriptMustReturnBoolean() {
        assertEquals("ERROR", pipeline(2, "result = 100", "result = 'true';").status());
        assertEquals("ERROR", pipeline(2, "result = 100", "true;").status());
    }
}
