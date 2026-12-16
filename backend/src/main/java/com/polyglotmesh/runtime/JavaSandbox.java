package com.polyglotmesh.runtime;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/** Runs standalone Java source in a disposable Linux container, never in the host JVM. */
public final class JavaSandbox {
    public static final String IMAGE = "eclipse-temurin:21-jdk";
    private static final String LABEL = "com.polyglotmesh.runner=java";
    private static final int MAX_STDIN_BYTES = 16_384;
    private static final String COMPILER_BASE64 = compilerBase64();
    private static final String JVM_FLAGS = "-Xmx128m -XX:ActiveProcessorCount=1 -XX:-UsePerfData " +
        "-Djava.io.tmpdir=/tmp -Duser.home=/tmp -Dfile.encoding=UTF-8 ";
    private static final String LAUNCHER_BASE64 = base64(
        "java " + JVM_FLAGS + "--source 21 /tmp/EntryCompiler.java /tmp && " +
        "IFS= read -r entry < /tmp/entrypoint && " +
        "exec java " + JVM_FLAGS + "-cp /tmp/classes \"$entry\" < /tmp/stdin\n");

    private static String base64(String value) {
        return Base64.getEncoder().encodeToString(value.getBytes(StandardCharsets.UTF_8));
    }

    private static String compilerBase64() {
        try (var stream = JavaSandbox.class.getResourceAsStream("/java-runner/EntryCompiler.java")) {
            if (stream == null) throw new IllegalStateException("Missing Java entry compiler resource");
            return Base64.getEncoder().encodeToString(stream.readAllBytes());
        } catch (IOException e) {
            throw new IllegalStateException("Cannot read Java entry compiler resource", e);
        }
    }
    private final Semaphore slots = new Semaphore(2, true);
    private final AtomicBoolean cleanupFailed = new AtomicBoolean();
    private final String docker;
    private final long timeoutMs;

    public JavaSandbox() { this("docker", 30_000); }
    // Package-private seam for testing process handling without a Docker daemon.
    JavaSandbox(String docker, long timeoutMs) {
        this.docker = docker;
        this.timeoutMs = timeoutMs;
    }

    public record Outcome(String status, String output, String error) {}
    private record Command(int exit, boolean timedOut, String output) {}

    public Outcome execute(String code, String stdin, int outputLimit) {
        byte[] source = code.getBytes(StandardCharsets.UTF_8);
        byte[] input = stdin.getBytes(StandardCharsets.UTF_8);
        if (input.length > MAX_STDIN_BYTES)
            return new Outcome("ERROR", "", "Java stdin must be at most 16384 UTF-8 bytes");
        if (cleanupFailed.get())
            return new Outcome("ERROR", "", "Java runner paused after failed cleanup. Remove leftover runner containers and restart the backend.");
        if (!slots.tryAcquire())
            return new Outcome("ERROR", "", "Two Java executions are already running; retry shortly");
        String name = "polyglotmesh-java-" + UUID.randomUUID();
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs);
        boolean created = false, creationUncertain = false, interrupted = false;
        Outcome outcome = new Outcome("ERROR", "", "Java runner failed");
        try {
            // Create before starting so cleanup always has a unique container name.
            creationUncertain = true;
            Command create = command(createArgs(name, source.length, input.length), new byte[0], 4096, deadline);
            if (create.timedOut()) {
                outcome = new Outcome("TIMEOUT", "", "Java container creation timed out");
            } else if (create.exit() != 0) {
                creationUncertain = false;
                outcome = new Outcome("ERROR", create.output(),
                    "Could not create Java container. Start Docker Desktop (Linux containers) and run docker pull " + IMAGE);
            } else {
                created = true;
                creationUncertain = false;
                byte[] payload = new byte[source.length + input.length];
                System.arraycopy(source, 0, payload, 0, source.length);
                System.arraycopy(input, 0, payload, source.length, input.length);
                Command run = command(List.of(docker, "start", "--attach", "--interactive", name),
                    payload, Math.max(128, Math.min(outputLimit, 65_536)), deadline);
                if (run.timedOut()) {
                    outcome = new Outcome("TIMEOUT", run.output(), "Java compilation/execution exceeded " + timeoutMs + " ms");
                } else {
                    // Inspect the container rather than relying on the CLI transport exit code alone.
                    Command state = command(List.of(docker, "inspect", "--format",
                        "{{.State.Status}} {{.State.ExitCode}} {{.State.OOMKilled}}", name), new byte[0], 1024, deadline);
                    String[] fields = state.output().trim().split("\\s+");
                    if (state.timedOut()) {
                        outcome = new Outcome("TIMEOUT", run.output(), "Java execution deadline exceeded");
                    } else if (state.exit() != 0 || fields.length != 3 || !fields[0].equals("exited")) {
                        outcome = new Outcome("ERROR", run.output(), "Java container did not report a completed execution");
                    } else if (fields[2].equals("true")) {
                        outcome = new Outcome("ERROR", run.output(), "Java container memory limit exceeded");
                    } else if (fields[1].equals("0") && run.exit() == 0) {
                        outcome = new Outcome("OK", run.output(), "");
                    } else {
                        outcome = new Outcome("ERROR", run.output(), "Java compilation or execution failed (exit " + fields[1] + "). See console diagnostics.");
                    }
                }
            }
        } catch (IOException e) {
            outcome = new Outcome("ERROR", "", "Docker CLI unavailable or failed. Start Docker Desktop and verify docker version.");
        } catch (InterruptedException e) {
            interrupted = true;
            outcome = new Outcome("ERROR", "", "Java execution interrupted");
        } finally {
            // Killing the Docker client alone does not reliably kill the container.
            if (created || creationUncertain) {
                boolean removed = false;
                try {
                    Command rm = command(List.of(docker, "rm", "--force", name), new byte[0], 1024,
                        System.nanoTime() + TimeUnit.SECONDS.toNanos(5));
                    removed = !rm.timedOut() && (rm.exit() == 0 ||
                        (!created && rm.output().contains("No such container")));
                } catch (IOException ignored) {
                    // A missing Docker executable cannot have created a container.
                    if (!created && outcome.error().startsWith("Docker CLI unavailable")) removed = true;
                } catch (InterruptedException e) {
                    interrupted = true;
                }
                if (!removed) {
                    cleanupFailed.set(true);
                    outcome = new Outcome("ERROR", outcome.output(), "Java container cleanup could not be confirmed: " + name +
                        ". Java runner paused; remove the container before restarting the backend.");
                }
            }
            slots.release();
            if (interrupted) Thread.currentThread().interrupt();
        }
        return outcome;
    }

    List<String> createArgs(String name, int sourceBytes, int stdinBytes) {
        // Interpolate only integer byte counts and trusted Base64-encoded runner code.
        // Submitted source and input remain bytes, never shell arguments or host mounts.
        String script = "umask 077; head -c " + sourceBytes + " > /tmp/Program.java && " +
            "head -c " + stdinBytes + " > /tmp/stdin && " +
            "printf %s " + COMPILER_BASE64 + " | base64 -d > /tmp/EntryCompiler.java && " +
            "printf %s " + LAUNCHER_BASE64 + " | base64 -d > /tmp/launch.sh && " +
            "exec timeout --signal=KILL 35s /bin/sh /tmp/launch.sh";
        return List.of(docker, "create", "--interactive", "--name", name,
            "--label", LABEL, "--pull", "never", "--network", "none", "--ipc", "none",
            "--read-only", "--tmpfs", "/tmp:rw,noexec,nosuid,nodev,size=32m,mode=1777",
            "--user", "65534:65534", "--cap-drop", "ALL", "--security-opt", "no-new-privileges",
            "--memory", "512m", "--memory-swap", "512m", "--cpus", "1", "--pids-limit", "64",
            "--log-driver", "none", "--workdir", "/tmp", "--entrypoint", "/bin/sh", IMAGE, "-c", script);
    }

    private Command command(List<String> args, byte[] input, int limit, long deadline)
            throws IOException, InterruptedException {
        if (System.nanoTime() >= deadline) return new Command(-1, true, "");
        Process process = new ProcessBuilder(args).redirectErrorStream(true).start();
        BoundedOutput output = new BoundedOutput(limit);
        // Drain and feed concurrently so neither pipe can deadlock the caller.
        Thread reader = Thread.ofVirtual().start(() -> {
            try (var stream = process.getInputStream()) {
                byte[] buf = new byte[4096];
                int count;
                while ((count = stream.read(buf)) != -1) output.append(buf, count);
            } catch (IOException ignored) { }
        });
        Thread writer = Thread.ofVirtual().start(() -> {
            try (var stream = process.getOutputStream()) { stream.write(input); }
            catch (IOException ignored) { }
        });
        try {
            long remaining = Math.max(0, deadline - System.nanoTime());
            boolean finished = process.waitFor(remaining, TimeUnit.NANOSECONDS);
            if (!finished) process.destroyForcibly();
            // Keep pipe cleanup bounded even if a daemon/CLI fails.
            reader.join(500);
            writer.join(200);
            return new Command(finished ? process.exitValue() : -1, !finished, output.text());
        } finally {
            if (process.isAlive()) process.destroyForcibly();
        }
    }

    private static final class BoundedOutput {
        private final int limit;
        private final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        private boolean truncated;
        BoundedOutput(int limit) { this.limit = limit; }
        synchronized void append(byte[] buf, int count) {
            int copied = Math.min(count, Math.max(0, limit - bytes.size()));
            bytes.write(buf, 0, copied);
            if (copied < count) truncated = true;
        }
        synchronized String text() {
            return bytes.toString(StandardCharsets.UTF_8) + (truncated ? "\n[output truncated]" : "");
        }
    }
}
