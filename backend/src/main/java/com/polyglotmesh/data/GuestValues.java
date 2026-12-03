package com.polyglotmesh.data;

import org.graalvm.polyglot.proxy.ProxyArray;
import org.graalvm.polyglot.proxy.ProxyHashMap;
import java.util.*;

/** Convert collections to GraalVM proxies rather than opening host-object reflection. */
public final class GuestValues {
    private GuestValues() {}
    public static Object wrap(Object object) {
        if (object instanceof Map<?, ?> map) {
            Map<Object, Object> copy = new LinkedHashMap<>();
            map.forEach((key, value) -> copy.put(String.valueOf(key), wrap(value)));
            return ProxyHashMap.from(copy);
        }
        if (object instanceof List<?> list) {
            return ProxyArray.fromList(list.stream().map(GuestValues::wrap).toList());
        }
        return object;
    }
}
