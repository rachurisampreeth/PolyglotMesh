# JS-only Native Image fallback

If the full Spring Boot + GraalPy native build cannot compile, this is an independent **minimum native-image proof** for the original Day 13 contingency. It runs one isolated GraalJS expression and prints `42` in a standalone native executable.

Use GraalVM JDK 25.3.x and the platform compiler toolchain:

```bat
cd fallback-native-js
mvn -Pnative native:compile
```

The resulting binary is under `target/`. This fallback is **not the entire application** and therefore does **not** satisfy the stricter full-Spring Native Image requirement. Never present it as such.
