# Standalone Java execution

The Java tab now uses the same `/api/execute` endpoint as the other languages. Spring Boot delegates Java single-mode requests to `JavaSandbox`, which starts a disposable Linux container with a JDK 21 image. A trusted compiler helper parses and compiles the submitted source with JDK 21 inside the container, finds the entry class without running static initializers, and launches it in a separate JVM inside the same container. No source is evaluated inside the Spring Boot JVM. Python and JavaScript continue to use the original GraalVM engine; the audit and pricing pipeline are unchanged.

## Windows setup

1. Start Docker Desktop and select Linux containers. Run `docker version` and confirm both Client and Server are listed.
2. Run `docker pull eclipse-temurin:21-jdk` once. The runner uses `--pull never`; the image is not downloaded during an execution request.
3. Start the backend from `backend` with `mvn spring-boot:run` (port 7071, loopback by default). Use the same GraalVM installation as before.
4. Start the frontend from `frontend` with `npm run dev` (port 7070). Run `npm ci` first only if dependencies are not installed.
5. Select Java, enter a full source file, and click Run Code or press Ctrl+Enter. The initial editor text may be retained by browser local storage; overwrite the Java sample if necessary.

## Example

```java
import java.util.Scanner;

public class Main {
    public static void main(String[] args) {
        Scanner sc = new Scanner(System.in);
        int n = sc.nextInt();
        System.out.println(n * n);
    }
}
```

Open the optional Input panel and enter `7` as plain text. The REST API represents this as `{"stdin":"7\n"}`. Expected console output: `49`. Java receives optional standard input only; the JSON pricing fields and GraalVM `input` and `db` proxies do not apply. No interactive terminal or multi-file dependency support is provided. Class declaration order is irrelevant. A top-level type must expose `public static void main(String[] args)` (or varargs). If multiple top-level types expose main, a type named `Main` takes priority; otherwise the runner reports ambiguity. A single package declaration is supported, and the source filename is chosen to match the public type. The displayed editor tab name need not match the class name.

## Limits

| Control | Value |
| --- | --- |
| Deadline | 30 seconds for container creation, compilation, run and exit inspection; cleanup has an additional bounded 5-second attempt |
| Container RAM / swap | 512 MiB / no extra swap |
| JVM heap | 128 MiB |
| CPU quota | 1 core |
| Process/thread quota | 64 |
| Concurrent Java jobs | 2; extra requests rejected |
| Source code | Existing 16,000-character default |
| Standard input | 16 KiB UTF-8 |
| Console capture | Existing output limit (32 KiB default, max 64 KiB for Java); excess output is discarded |
| Writable storage | 32 MiB `/tmp` tmpfs, no host mounts |
| Network | Docker network `none` |
| User and privileges | UID/GID 65534, all Linux capabilities dropped, no-new-privileges |

The runner sends source and stdin over Docker's attached input stream using byte lengths, not through shell interpolation or host-directory mounts. Standard output and error are combined. Compiler diagnostics and runtime exceptions are shown in the existing console with `ERROR`; a timeout yields `TIMEOUT`, and a confirmed container OOM yields `ERROR`. Guest output is untrusted text. `result` is null for Java: print using `System.out.println`.

An in-container 35-second watchdog provides a secondary best-effort stop if the backend disappears; it does not replace the host-side forced removal.

Docker availability is checked when a Java run is requested; `/api/health` advertises language support, not Docker readiness. No Docker is needed for Python or JavaScript. If cleanup fails the Java runner pauses until you manually clean up and restart the backend. To inspect leftover runner containers (especially after a crash):

```powershell
docker ps -a --filter "label=com.polyglotmesh.runner=java"
```

Only after confirming no Java execution is active, remove any leftover runner container by its exact name with `docker rm -f <container-name>`. Do not remove unrelated containers.

## Verification

Run normal backend tests with `mvn test`. For real Docker tests, from the backend folder in PowerShell:

```powershell
$env:POLYGLOTMESH_TEST_DOCKER = '1'
mvn test
Remove-Item Env:POLYGLOTMESH_TEST_DOCKER
```

The opt-in tests check Java stdout/stdin, entry-class detection, ambiguity and missing entries, compiler errors, runtime errors, truncation, root filesystem write denial and timeout recovery. The ordinary tests check arguments, missing Docker, and invalid input without a daemon. Build the frontend with `npm run build`. Then test Java, Python, JavaScript, HashMap Audit and the pricing pipeline in the browser. Confirm runner containers disappear after requests.

## Security scope

This is a local development runner, not a hardened public code-execution service. Docker shares a kernel with its Linux host/VM and is not a complete hostile multi-tenant boundary. Guest code can read non-sensitive files inside the image and write inside its own temporary workspace. The backend process must have Docker access, which is a highly privileged capability; never expose it or the API to untrusted users. The mutable image tag is convenient for local use; pin and verify a digest, patch the image, and use a dedicated sandbox host or microVM plus authentication, quotas and independent security review before any external deployment. Python/JavaScript retain their original limitations.
