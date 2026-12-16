package com.polyglotmesh;

import com.polyglotmesh.data.MongoData;
import org.bson.Document;
import org.junit.jupiter.api.*;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;

class MongoDataTest {
    static MongoTestData fixture;
    static MongoData db;
    @BeforeAll static void start() { fixture = new MongoTestData(); db = fixture.seeded(); }
    @AfterAll static void stop() { if (fixture != null) fixture.close(); }
    @Test void readsSeededProductsAndOrders() {
        assertEquals(3, db.find("products").size());
        assertEquals(2, db.find("orders").size());
    }
    @Test void filtersProducts() {
        assertEquals("Keyboard", db.find("products", Map.of("id", "p2")).get(0).get("name"));
        assertEquals(1, db.find("products", Map.of("stock", 30)).size());
    }
    @Test void rejectsUnknownCollectionsAndOperators() {
        assertThrows(IllegalArgumentException.class, () -> db.find("secrets"));
        assertThrows(IllegalArgumentException.class, () -> db.find("products", Map.of("$where", "true")));
        assertThrows(IllegalArgumentException.class, () -> db.find("products", Map.of("id", Map.of("$ne", "x"))));
    }
    @Test void seedDoesNotOverwritePersistedData() {
        var products = fixture.template.getCollection("products");
        try {
            products.updateOne(new Document("_id", "p2"), new Document("$set", new Document("stock", 42).append("privateField", "not exposed")));
            MongoData fresh = fixture.seeded();
            assertEquals(42, fresh.product("p2").get("stock"));
            assertFalse(fresh.product("p2").containsKey("privateField"));
            assertEquals(3, products.countDocuments());
        } finally {
            products.updateOne(new Document("_id", "p2"), new Document("$set", new Document("stock", 30)).append("$unset", new Document("privateField", "")));
        }
    }
}
