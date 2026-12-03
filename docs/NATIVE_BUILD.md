# Native Image build — actual steps and limitations

## Full Spring Boot native application (primary objective)

1. Install a **GraalVM JDK 25** compatible with the pinned `org.graalvm.polyglot:*:25.3.4.1`. Confirm `java -version`, `mvn -version`, and `native-image --version` all resolve to the same GraalVM JDK install.
2. On Windows, install **Visual Studio 2022 Build Tools** using the **Desktop development with C++** workload; include MSVC x64 compiler and Windows 10/11 SDK. Open the **x64 Native Tools Command Prompt** and check `cl` prints the Microsoft C/C++ compiler version. This is *not* VS Code.
3. From `backend`:

```cmd
mvn clean test
mvn -Pnative native:compile
```

4. If successful, run `target/polyglotmesh-backend.exe` on Windows or `target/polyglotmesh-backend` on Linux. Stop the running JVM backend first to free port 7071.
5. Verify **all** features in the binary: GET health, Python and JS hello, HashMap audit, file-read blocked, loop canceled, pipeline, H2 CRUD, compare metrics and mock HTTP endpoint.
6. Save the output of `native-image --version`, the full native build log, file size, startup CSV and screenshots. Native-image compilation may take substantial memory and build time.

### AOT reachability/hints

`backend/src/main/java/com/polyglotmesh/config/AotHints.java` registers DTO/entity reflection in addition to Spring Boot's built-in AOT support. Native-image failures may still require additional hints for GraalPy/Truffle/platform-specific classes; diagnose from the exact build output. This ZIP has **not** been compiled into a native binary in the current execution environment.

### Common Windows error

`Failed to find vcvarsall.bat` means the MSVC compiler toolchain is unavailable. Install the correct workload and run from x64 Native Tools Prompt. This is unrelated to application code.

### Version warning

A Java 21 GraalVM runtime with Polyglot language dependencies `25.3.4.1` may fall back to an interpreter and be incompatible with the optimizing runtime. Use matching GraalVM JDK 25, not a random JDK21 and mismatched Polyglot version. Do not bypass runtime version checks as a substitute for compatibility.

### Linux

Use GraalVM JDK25 (with native-image), GCC/toolchain (`build-essential`) and development headers for your platform. Build and test on the **same operating system** you intend to execute on: Linux binaries aren't Windows EXEs.

## Fallback (original Day 13 contingency)

`fallback-native-js` is a self-contained JS-only **CLI** example. Under GraalVM JDK25 with native compiler tools:

```cmd
cd fallback-native-js
mvn package native:compile
```

The fallback is proof of a smaller native image; **it is not a native-compiled Spring Boot server** and **does not satisfy** any requirement mandating the full application be native. Clearly label it as a contingency.

## Measurement

After the full application binary and JAR both exist and both work, run:

```cmd
python scripts/startup_benchmark.py --native backend\target\polyglotmesh-backend.exe --runs 3
```

This writes real numbers to `docs/results/startup.csv`. Measure readiness at `/api/health`, run several iterations, save screenshot of both startup logs, avoid claiming particular speedups without evidence. Also compare executable size and peak memory only with measured values.

References: https://docs.spring.io/spring-boot/3.5/how-to/native-image/developing-your-first-application.html ; https://www.graalvm.org/reference-manual/embed-languages/
