package com.polyglotmesh;

import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoClients;
import com.polyglotmesh.data.MongoData;
import org.springframework.data.mongodb.core.MongoTemplate;
import java.util.UUID;

/** Each test class uses a fresh real MongoDB database, never the application catalog. */
final class MongoTestData implements AutoCloseable {
    static final String URI = System.getenv().getOrDefault("POLYGLOTMESH_TEST_MONGODB_URI",
        "mongodb://127.0.0.1:27017/?serverSelectionTimeoutMS=3000&connectTimeoutMS=3000&socketTimeoutMS=5000");
    final String name = "polyglotmesh_test_" + UUID.randomUUID().toString().replace("-", "");
    final MongoClient client = MongoClients.create(URI);
    final MongoTemplate template = new MongoTemplate(client, name);
    MongoData seeded() {
        MongoData data = new MongoData(template);
        data.seed();
        return data;
    }
    @Override public void close() {
        try { client.getDatabase(name).drop(); }
        finally { client.close(); }
    }
}
