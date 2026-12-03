package com.polyglotmesh.fallback;

import org.graalvm.polyglot.Context;
import org.graalvm.polyglot.HostAccess;
import org.graalvm.polyglot.io.IOAccess;

/** Isolated JS-only native-image proof; NOT a substitute for the full Spring backend. */
public class NativeJsFallback {
    public static void main(String[] args) {
        try (Context context = Context.newBuilder("js")
                .allowHostAccess(HostAccess.NONE)
                .allowHostClassLookup(name -> false)
                .allowIO(IOAccess.NONE)
                .allowCreateThread(false)
                .allowNativeAccess(false)
                .allowCreateProcess(false)
                .build()) {
            var value = context.eval("js", "21 * 2");
            System.out.println("PolyglotMesh native JS fallback: " + value.asInt());
        }
    }
}
