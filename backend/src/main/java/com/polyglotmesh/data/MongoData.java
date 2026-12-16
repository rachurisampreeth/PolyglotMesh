package com.polyglotmesh.data;

import com.mongodb.MongoException;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.MongoDatabase;
import com.mongodb.client.model.UpdateOptions;
import org.bson.Document;
import org.graalvm.polyglot.proxy.ProxyExecutable;
import org.graalvm.polyglot.proxy.ProxyObject;
import org.springframework.stereotype.Component;
import org.springframework.data.mongodb.core.MongoTemplate;
import jakarta.annotation.PostConstruct;
import java.util.*;

/** MongoDB-backed catalog. Only the approved collections and fields are exposed. */
@Component
public class MongoData {
    private static final Map<String, List<String>> FIELDS = Map.of(
        "products", List.of("id", "name", "price", "stock"),
        "orders", List.of("id", "productId", "quantity", "status"));
    private static final int MAX_ROWS = 1000;
    private final MongoDatabase database;

    public MongoData(MongoTemplate template) {
        this.database = template.getDb();
    }

    /** Stable IDs and insert-only defaults: restarting does not overwrite edits. */
    @PostConstruct
    public void seed() {
        try {
            database.runCommand(new Document("ping", 1));
            seed("products", "p1", new Document("name", "Laptop").append("price", 50000).append("stock", 8));
            seed("products", "p2", new Document("name", "Keyboard").append("price", 1500).append("stock", 30));
            seed("products", "p3", new Document("name", "Mouse").append("price", 700).append("stock", 60));
            seed("orders", "o1", new Document("productId", "p2").append("quantity", 2).append("status", "NEW"));
            seed("orders", "o2", new Document("productId", "p1").append("quantity", 1).append("status", "PAID"));
        } catch (MongoException e) {
            throw new IllegalStateException("MongoDB initialization failed. Start the local MongoDB service and check the connection settings.", e);
        }
    }

    private void seed(String collection, String id, Document fields) {
        database.getCollection(collection).updateOne(new Document("_id", id),
            new Document("$setOnInsert", fields), new UpdateOptions().upsert(true));
    }

    public List<String> collections() { return List.of("products", "orders"); }
    public List<Map<String, Object>> find(String collection) { return find(collection, Map.of()); }

    public List<Map<String, Object>> find(String collection, Map<String, Object> filter) {
        List<String> allowed = collection == null ? null : FIELDS.get(collection);
        if (allowed == null) throw new IllegalArgumentException("Unknown collection: " + collection);
        Map<String, Object> safeFilter = filter == null ? Map.of() : filter;
        if (safeFilter.size() > 3) throw new IllegalArgumentException("Too many filter keys");
        Document query = new Document();
        for (var entry : safeFilter.entrySet()) {
            String key = entry.getKey();
            Object value = entry.getValue();
            if (!allowed.contains(key) || !(value instanceof String || value instanceof Number || value instanceof Boolean))
                throw new IllegalArgumentException("Only exact scalar filters on known fields are supported");
            if (value instanceof Number n && !Double.isFinite(n.doubleValue()))
                throw new IllegalArgumentException("Filter number must be finite");
            // Explicit equality prevents MongoDB query-operator injection.
            query.put(key.equals("id") ? "_id" : key, new Document("$eq", value));
        }
        Document projection = new Document("_id", 1);
        for (String key : allowed) if (!key.equals("id")) projection.put(key, 1);
        List<Map<String, Object>> rows = new ArrayList<>();
        try {
            MongoCollection<Document> source = database.getCollection(collection);
            for (Document row : source.find(query).projection(projection).sort(new Document("_id", 1)).limit(MAX_ROWS)) {
                Map<String, Object> exposed = new LinkedHashMap<>();
                for (String key : allowed) {
                    Object value = row.get(key.equals("id") ? "_id" : key);
                    if (!(value instanceof String || value instanceof Integer || value instanceof Long || value instanceof Double || value instanceof Boolean))
                        throw new IllegalStateException("Invalid catalog document field: " + key);
                    if (value instanceof Double d && !Double.isFinite(d))
                        throw new IllegalStateException("Invalid catalog numeric field: " + key);
                    exposed.put(key, value);
                }
                rows.add(Collections.unmodifiableMap(exposed));
            }
        } catch (MongoException e) {
            // Do not disclose connection strings or server internals to guest scripts.
            throw new Unavailable();
        }
        return List.copyOf(rows);
    }

    public Map<String, Object> product(String id) {
        Map<String, Object> product = find("products", Map.of("id", id)).stream().findFirst()
            .orElseThrow(() -> new IllegalArgumentException("Unknown product: " + id));
        Object price = product.get("price"), stock = product.get("stock");
        if (!(price instanceof Number p) || p.doubleValue() < 0 || p.doubleValue() > 1e12
                || !(stock instanceof Number s) || s.doubleValue() < 0 || s.doubleValue() > Integer.MAX_VALUE
                || s.doubleValue() != s.intValue())
            throw new IllegalStateException("Invalid product price or stock in MongoDB");
        return product;
    }

    /** Guest code gets a bounded read-only query interface, not the database client. */
    public ProxyObject guestProxy() {
        ProxyExecutable find = args -> {
            if (args.length != 1 || !args[0].isString()) throw new IllegalArgumentException("Use db.find('products')");
            return GuestValues.wrap(find(args[0].asString()));
        };
        return ProxyObject.fromMap(new HashMap<>(Map.of("find", find)));
    }

    public static final class Unavailable extends RuntimeException {
        public Unavailable() { super("MongoDB is unavailable. Check the local database service."); }
    }
}
