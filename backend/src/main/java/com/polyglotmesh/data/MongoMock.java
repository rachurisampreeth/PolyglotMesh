package com.polyglotmesh.data;

import org.graalvm.polyglot.proxy.ProxyExecutable;
import org.graalvm.polyglot.proxy.ProxyObject;
import org.springframework.stereotype.Component;
import java.util.*;

/** In-memory, intentionally read-only Mongo-like interface; never talks to a real database. */
@Component
public class MongoMock {
    private final Map<String, List<Map<String, Object>>> collections = Map.of(
        "products", List.of(
            Map.of("id", "p1", "name", "Laptop", "price", 50000, "stock", 8),
            Map.of("id", "p2", "name", "Keyboard", "price", 1500, "stock", 30),
            Map.of("id", "p3", "name", "Mouse", "price", 700, "stock", 60)),
        "orders", List.of(
            Map.of("id", "o1", "productId", "p2", "quantity", 2, "status", "NEW"),
            Map.of("id", "o2", "productId", "p1", "quantity", 1, "status", "PAID")));

    public List<String> collections() { return List.copyOf(collections.keySet()); }
    public List<Map<String, Object>> find(String collection) { return find(collection, Map.of()); }
    public List<Map<String, Object>> find(String collection, Map<String, Object> filter) {
        if (!collections.containsKey(collection)) throw new IllegalArgumentException("Unknown collection: " + collection);
        Map<String, Object> safeFilter = filter == null ? Map.of() : filter;
        if (safeFilter.size() > 3) throw new IllegalArgumentException("Too many filter keys");
        return collections.get(collection).stream().filter(row -> safeFilter.entrySet().stream()
            .allMatch(e -> Objects.equals(row.get(e.getKey()), e.getValue())))
            .map(Map::copyOf).toList();
    }
    public Map<String, Object> product(String id) {
        return find("products").stream().filter(p -> p.get("id").equals(id)).findFirst()
            .orElseThrow(() -> new IllegalArgumentException("Unknown product: " + id));
    }
    /** Exposes only one callable member to guest code, with no arbitrary Java host access. */
    public ProxyObject guestProxy() {
        ProxyExecutable find = args -> {
            if (args.length != 1 || !args[0].isString()) throw new IllegalArgumentException("Use db.find('products')");
            return GuestValues.wrap(find(args[0].asString()));
        };
        Map<String, Object> exposed = new HashMap<>();
        exposed.put("find", find);
        return ProxyObject.fromMap(exposed);
    }
}
