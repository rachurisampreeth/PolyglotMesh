package com.polyglotmesh.runtime;

import org.graalvm.polyglot.Value;
import org.graalvm.polyglot.proxy.ProxyArray;
import org.graalvm.polyglot.proxy.ProxyHashMap;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Bounded JSON tree; nested proxies wrap the original Java containers, not copies. */
final class AuditMapProxy implements ProxyHashMap {
    private static final int MAX_ENTRIES = 1000, MAX_KEY = 80, MAX_STRING = 16384;
    private static final int MAX_DEPTH = 10, MAX_BYTES = 1024 * 1024;
    private final Map<String, Object> root;
    private final Map<String, Object> map;

    AuditMapProxy(Map<String, Object> map) { this(map, map); }
    private AuditMapProxy(Map<String, Object> root, Map<String, Object> map) {
        this.root = root;
        this.map = map;
    }

    static Map<String, Object> validatedCopy(Map<String, Object> input) {
        try {
            if (input == null) throw invalid("Audit input must be a JSON object");
            return snapshot(input);
        } catch (IllegalArgumentException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, ex.getMessage());
        }
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> snapshot(Map<String, Object> input) {
        return (Map<String, Object>) walk(input, new Budget(), 1, true);
    }

    private static IllegalArgumentException invalid(String message) {
        return new IllegalArgumentException(message);
    }

    private static String key(Object key) {
        if (!(key instanceof String name) || name.isEmpty() || name.length() > MAX_KEY)
            throw invalid("Audit keys must be strings of 1-80 characters");
        return name;
    }

    private static final class Budget {
        private int entries, bytes;
        void bytes(int n) {
            bytes += n;
            if (bytes > MAX_BYTES) throw invalid("Audit data exceeds the 1 MiB JSON size limit");
        }
        void entry() {
            if (++entries > MAX_ENTRIES) throw invalid("Audit data is limited to 1000 total map entries and array elements");
        }
        void container(int depth) {
            if (depth > MAX_DEPTH) throw invalid("Audit data is limited to 10 container levels");
            bytes(2); // opening and closing braces or brackets
        }
        void string(String value) {
            // Conservative compact JSON UTF-8 size, including escape sequences.
            bytes(2);
            for (int i = 0; i < value.length(); i++) {
                char c = value.charAt(i);
                if (c == '"' || c == '\\' || c == '\b' || c == '\f' || c == '\n' || c == '\r' || c == '\t') bytes(2);
                else if (c < 32) bytes(6);
                else if (Character.isHighSurrogate(c) && i + 1 < value.length() && Character.isLowSurrogate(value.charAt(i + 1))) {
                    bytes(4); i++;
                } else if (Character.isSurrogate(c)) bytes(6);
                else bytes(c < 128 ? 1 : c < 2048 ? 2 : 3);
            }
        }
        void member(String name, boolean comma) {
            entry();
            if (comma) bytes(1);
            string(name);
            bytes(1);
        }
        void element(boolean comma) {
            entry();
            if (comma) bytes(1);
        }
    }

    /** Validate a tree in place or create a deep, detached Java snapshot. */
    private static Object walk(Object value, Budget b, int depth, boolean copy) {
        if (value instanceof Map<?, ?> source) {
            b.container(depth);
            Map<String, Object> result = copy ? new LinkedHashMap<>() : null;
            boolean comma = false;
            for (var entry : source.entrySet()) {
                String name = key(entry.getKey());
                b.member(name, comma);
                Object child = walk(entry.getValue(), b, depth + 1, copy);
                if (copy) result.put(name, child);
                comma = true;
            }
            return copy ? result : value;
        }
        if (value instanceof List<?> source) {
            b.container(depth);
            List<Object> result = copy ? new ArrayList<>() : null;
            boolean comma = false;
            for (Object item : source) {
                b.element(comma);
                Object child = walk(item, b, depth + 1, copy);
                if (copy) result.add(child);
                comma = true;
            }
            return copy ? result : value;
        }
        return scalar(value, b);
    }

    private static Object scalar(Object value, Budget b) {
        if (value == null) { b.bytes(4); return null; }
        if (value instanceof Boolean flag) { b.bytes(flag ? 4 : 5); return flag; }
        if (value instanceof String text) {
            if (text.length() > MAX_STRING) throw invalid("Audit strings are limited to 16384 characters");
            b.string(text);
            return text;
        }
        if (value instanceof Number n && Double.isFinite(n.doubleValue())) {
            Number normalized;
            if (n instanceof Byte || n instanceof Short || n instanceof Integer || n instanceof Long) normalized = n.longValue();
            else normalized = n.doubleValue();
            b.bytes(normalized.toString().length());
            return normalized;
        }
        throw invalid("Audit values must be JSON objects, arrays, strings, finite numbers, booleans or null");
    }

    /** Convert newly assigned guest collections while the context is open; retain no guest Values. */
    private static Object fromGuest(Value value, Budget b, int depth) {
        if (value.isNull()) return scalar(null, b);
        if (value.isBoolean()) return scalar(value.asBoolean(), b);
        if (value.isString()) return scalar(value.asString(), b);
        if (value.isNumber()) {
            if (value.fitsInLong()) return scalar(value.asLong(), b);
            if (value.fitsInDouble()) return scalar(value.asDouble(), b);
            throw invalid("Audit numbers must be finite and representable in Java");
        }
        if (value.isHostObject() || value.canExecute() || value.canInstantiate())
            throw invalid("Audit cannot store host objects or executable values");
        if (value.hasHashEntries()) {
            b.container(depth);
            Map<String, Object> result = new LinkedHashMap<>();
            Value entries = value.getHashEntriesIterator();
            while (entries.hasIteratorNextElement()) {
                Value pair = entries.getIteratorNextElement();
                Value k = pair.getArrayElement(0);
                if (!k.isString()) throw invalid("Audit keys must be strings");
                String name = key(k.asString());
                b.member(name, !result.isEmpty());
                result.put(name, fromGuest(pair.getArrayElement(1), b, depth + 1));
            }
            return result;
        }
        if (value.hasArrayElements()) {
            b.container(depth);
            long size = value.getArraySize();
            if (size > MAX_ENTRIES || size < 0) throw invalid("Audit arrays are limited to 1000 elements");
            List<Object> result = new ArrayList<>();
            for (long i = 0; i < size; i++) {
                b.element(i != 0);
                result.add(fromGuest(value.getArrayElement(i), b, depth + 1));
            }
            return result;
        }
        throw invalid("Audit values must be JSON-compatible data");
    }

    private static Object assigned(Value value) { return fromGuest(value, new Budget(), 1); }
    private void validateRoot() { walk(root, new Budget(), 1, false); }

    // A previously removed nested view cannot be used to grow detached Java trees.
    private static boolean containsIdentity(Object tree, Object target) {
        if (tree == target) return true;
        if (tree instanceof Map<?, ?> m) {
            for (Object child : m.values()) if (containsIdentity(child, target)) return true;
        } else if (tree instanceof List<?> l) {
            for (Object child : l) if (containsIdentity(child, target)) return true;
        }
        return false;
    }
    private void requireAttached(Object container) {
        if (!containsIdentity(root, container)) throw invalid("Audit collection is no longer attached to the shared map");
    }

    @SuppressWarnings("unchecked")
    private Object view(Object value) {
        if (value instanceof Map<?, ?> m) return new AuditMapProxy(root, (Map<String, Object>) m);
        if (value instanceof List<?> l) return new AuditArrayProxy((List<Object>) l);
        return value;
    }

    @Override public long getHashSize() { return map.size(); }
    @Override public boolean hasHashEntry(Value key) { return key.isString() && map.containsKey(key.asString()); }
    @Override public Object getHashValue(Value key) { return key.isString() ? view(map.get(key.asString())) : null; }
    @Override public void putHashEntry(Value key, Value value) {
        if (!key.isString()) throw invalid("Audit keys must be strings");
        String name = key(key.asString());
        requireAttached(map);
        Object next = assigned(value);
        boolean existed = map.containsKey(name);
        Object previous = map.put(name, next);
        try { validateRoot(); }
        catch (IllegalArgumentException ex) {
            if (existed) map.put(name, previous); else map.remove(name);
            throw ex;
        }
    }
    @Override public boolean removeHashEntry(Value key) {
        if (!hasHashEntry(key)) return false;
        requireAttached(map);
        map.remove(key.asString());
        return true;
    }
    @Override public Object getHashEntriesIterator() {
        // Iterator entries themselves are snapshots; nested values retain guarded live views.
        Map<Object, Object> entries = new LinkedHashMap<>();
        map.forEach((name, value) -> entries.put(name, view(value)));
        return ProxyHashMap.from(entries).getHashEntriesIterator();
    }

    private final class AuditArrayProxy implements ProxyArray {
        private final List<Object> list;
        AuditArrayProxy(List<Object> list) { this.list = list; }
        @Override public long getSize() { return list.size(); }
        private int index(long i) {
            if (i < 0 || i >= list.size()) throw new ArrayIndexOutOfBoundsException();
            return (int) i;
        }
        @Override public Object get(long i) { return view(list.get(index(i))); }
        @Override public void set(long i, Value value) {
            requireAttached(list);
            boolean append = i == list.size();
            int position = append ? list.size() : index(i);
            Object next = assigned(value);
            Object previous = append ? null : list.set(position, next);
            if (append) list.add(next);
            try { validateRoot(); }
            catch (IllegalArgumentException ex) {
                if (append) list.remove(position); else list.set(position, previous);
                throw ex;
            }
        }
        @Override public boolean remove(long i) {
            if (i < 0 || i >= list.size()) return false;
            requireAttached(list);
            list.remove((int) i);
            return true;
        }
    }
}
