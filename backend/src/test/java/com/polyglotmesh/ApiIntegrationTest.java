package com.polyglotmesh;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.AfterAll;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.autoconfigure.web.reactive.AutoConfigureWebTestClient;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
    "spring.datasource.url=jdbc:h2:mem:integration;DB_CLOSE_DELAY=-1", "mesh.mock-delay-ms=0"})
@AutoConfigureWebTestClient
class ApiIntegrationTest {
    static final MongoTestData fixture = new MongoTestData();
    @DynamicPropertySource static void mongoProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.data.mongodb.uri", () -> MongoTestData.URI);
        registry.add("spring.data.mongodb.database", () -> fixture.name);
    }
    @AfterAll static void cleanMongo() { fixture.close(); }
    @Autowired WebTestClient client;
    @Test void healthReturnsUp() { client.get().uri("/api/health").exchange().expectStatus().isOk().expectBody().jsonPath("$.status").isEqualTo("UP"); }
    @Test void invalidLanguageReturns400() {
        client.post().uri("/api/execute").contentType(MediaType.APPLICATION_JSON)
            .bodyValue("{\"mode\":\"single\",\"language\":\"ruby\",\"code\":\"puts 1\"}")
            .exchange().expectStatus().isBadRequest();
    }
    @Test void javaLanguageIsAdvertised() {
        client.get().uri("/api/health").exchange().expectStatus().isOk().expectBody()
            .jsonPath("$.languages[2]").isEqualTo("java");
    }
    @Test void javaRejectsNonStringStdin() {
        client.post().uri("/api/execute").contentType(MediaType.APPLICATION_JSON)
            .bodyValue("{\"mode\":\"single\",\"language\":\"java\",\"code\":\"class Main {}\",\"input\":{\"stdin\":42}}")
            .exchange().expectStatus().isBadRequest();
    }
    @Test @EnabledIfEnvironmentVariable(named = "POLYGLOTMESH_TEST_DOCKER", matches = "1")
    void javaExecutionReturnsConsoleAndStep() {
        // Docker startup, compilation and cleanup can exceed the default 5-second HTTP test timeout.
        var javaClient = client.mutate().responseTimeout(java.time.Duration.ofSeconds(60)).build();
        javaClient.post().uri("/api/execute").contentType(MediaType.APPLICATION_JSON)
            .bodyValue(java.util.Map.of("mode", "single", "language", "java", "code",
                "class Main { public static void main(String[] args) { System.out.println(42); } }"))
            .exchange().expectStatus().isOk().expectBody()
            .jsonPath("$.status").isEqualTo("OK")
            .jsonPath("$.output").isEqualTo("42\n")
            .jsonPath("$.steps[0].language").isEqualTo("java");
    }
    @Test void dataCollectionsAvailable() { client.get().uri("/api/data/products").exchange().expectStatus().isOk().expectBody().jsonPath("$[0].id").exists(); }
    @Test void dataFilterUsesMongo() {
        client.post().uri("/api/data/query").contentType(MediaType.APPLICATION_JSON)
            .bodyValue("{\"collection\":\"products\",\"filter\":{\"id\":\"p2\"}}")
            .exchange().expectStatus().isOk().expectBody().jsonPath("$[0].name").isEqualTo("Keyboard");
    }
    @Test void rejectsQueryOperators() {
        client.post().uri("/api/data/query").contentType(MediaType.APPLICATION_JSON)
            .bodyValue("{\"collection\":\"products\",\"filter\":{\"id\":{\"$ne\":\"p2\"}}}")
            .exchange().expectStatus().isBadRequest();
    }
    @Test void benchmarkUsesThreeAdaptersAndPersistsSummary() {
        var benchmarkClient = client.mutate().responseTimeout(java.time.Duration.ofMinutes(4)).build();
        benchmarkClient.post().uri("/api/compare-metrics").contentType(MediaType.APPLICATION_JSON)
            .bodyValue("{\"pricing\":{\"productId\":\"p2\",\"quantity\":2,\"discountPercent\":10},\"iterations\":2,\"operations\":100}")
            .exchange().expectStatus().isOk().expectBody()
            .jsonPath("$.equalResults").isEqualTo(true)
            .jsonPath("$.result.quote").isEqualTo(2700.0)
            .jsonPath("$.expectedChecksumCents").isEqualTo(54000000)
            .jsonPath("$.warmups").isEqualTo(2)
            .jsonPath("$.metrics.length()").isEqualTo(3)
            .jsonPath("$.metrics[0].sampleMs.length()").isEqualTo(2)
            .jsonPath("$.metrics[1].sampleMs.length()").isEqualTo(2)
            .jsonPath("$.metrics[2].sampleMs.length()").isEqualTo(2)
            .jsonPath("$.metrics[0].mismatches").isEqualTo(0);
        client.get().uri("/api/metrics/history").exchange().expectStatus().isOk().expectBody()
            .jsonPath("$[0].benchmarkVersion").isEqualTo("v2")
            .jsonPath("$[0].operations").isEqualTo(100);
    }
    @Test void benchmarkRejectsUnboundedWorkload() {
        client.post().uri("/api/compare-metrics").contentType(MediaType.APPLICATION_JSON)
            .bodyValue("{\"pricing\":{\"productId\":\"p2\",\"quantity\":2,\"discountPercent\":10},\"iterations\":1,\"operations\":100000}")
            .exchange().expectStatus().isBadRequest();
    }
    @Test void mockPriceComputesFormula() {
        client.post().uri("/mock/price").contentType(MediaType.APPLICATION_JSON)
            .bodyValue("{\"productId\":\"p2\",\"quantity\":2,\"discountPercent\":10}")
            .exchange().expectStatus().isOk().expectBody().jsonPath("$.total").isEqualTo(2700.0);
    }
}
