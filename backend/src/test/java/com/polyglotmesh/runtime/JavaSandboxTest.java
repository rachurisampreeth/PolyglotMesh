package com.polyglotmesh.runtime;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class JavaSandboxTest {
    private final JavaSandbox runner = new JavaSandbox();

    @Test void containerArgumentsEnforceIsolation() {
        List<String> args = runner.createArgs("polyglotmesh-java-test", 123, 9);
        assertTrue(args.containsAll(List.of("--network", "none", "--read-only", "--cap-drop", "ALL",
            "--security-opt", "no-new-privileges", "65534:65534", "--memory", "512m", "--memory-swap",
            "--cpus", "--pids-limit", "64", "--tmpfs", "--log-driver", "--pull", "never")));
        assertFalse(args.contains("--privileged"));
        assertFalse(args.contains("--mount"));
        assertFalse(args.contains("-v"));
        assertTrue(args.getLast().contains("head -c 123"));
        assertTrue(args.getLast().contains("head -c 9"));
    }

    @Test void missingDockerFailsWithoutRunningHostJava() {
        var unavailable = new JavaSandbox("polyglotmesh-nonexistent-docker-command", 1000);
        var result = unavailable.execute("class Main {}", "", 1024);
        assertEquals("ERROR", result.status());
        assertTrue(result.error().contains("Docker CLI unavailable"));
    }

    @Test void oversizedStdinRejectedBeforeDocker() {
        assertEquals("ERROR", runner.execute("class Main {}", "é".repeat(9000), 1024).status());
    }

    // Explicit opt-in: requires a running Linux Docker engine and pre-pulled image.
    @Test @EnabledIfEnvironmentVariable(named = "POLYGLOTMESH_TEST_DOCKER", matches = "1")
    void runsJavaWithStdin() {
        var result = runner.execute("""
            import java.util.Scanner;
            public class ArbitraryName {
                public static void main(String[] args) {
                    System.out.println(new Scanner(System.in).nextInt() * 2);
                }
            }
            """, "21\n", 1024);
        assertEquals("OK", result.status(), result.error() + result.output());
        assertEquals("42", result.output().strip());
    }

    @Test @EnabledIfEnvironmentVariable(named = "POLYGLOTMESH_TEST_DOCKER", matches = "1")
    void runsEntryClassAfterHelper() {
        var result = runner.execute("""
            class Product { int total() { return 60; } }
            public class Main {
                public static void main(String[] args) {
                    System.out.println(new Product().total());
                }
            }
            """, "", 1024);
        assertEquals("OK", result.status(), result.error() + result.output());
        assertEquals("60", result.output().strip());
    }

    @Test @EnabledIfEnvironmentVariable(named = "POLYGLOTMESH_TEST_DOCKER", matches = "1")
    void selectsUniqueEntryInPackageAndIgnoresFakeMainText() {
        var result = runner.execute("""
            package demo;
            class Helper { String fake = "public static void main(String[] args)"; }
            class Start { public static void main(String... args) { System.out.println("started"); } }
            """, "", 1024);
        assertEquals("OK", result.status(), result.error() + result.output());
        assertEquals("started", result.output().strip());
    }

    @Test @EnabledIfEnvironmentVariable(named = "POLYGLOTMESH_TEST_DOCKER", matches = "1")
    void prefersMainAndRejectsAmbiguousOrMissingEntries() {
        var preferred = runner.execute("""
            class Other { public static void main(String[] args) { System.out.println("other"); } }
            class Main { public static void main(String[] args) { System.out.println("main"); } }
            """, "", 1024);
        assertEquals("OK", preferred.status(), preferred.error() + preferred.output());
        assertEquals("main", preferred.output().strip());
        var ambiguous = runner.execute("""
            class A { public static void main(String[] args) {} }
            class B { public static void main(String[] args) {} }
            """, "", 2048);
        assertEquals("ERROR", ambiguous.status());
        assertTrue(ambiguous.output().contains("Multiple main classes"), ambiguous.output());
        var missing = runner.execute("class A {}", "", 2048);
        assertEquals("ERROR", missing.status());
        assertTrue(missing.output().contains("No entry point found"), missing.output());
    }

    @Test @EnabledIfEnvironmentVariable(named = "POLYGLOTMESH_TEST_DOCKER", matches = "1")
    void reportsCompilerAndRuntimeErrors() {
        var bad = runner.execute("class Main { public static void main(String[] args) { missing; } }", "", 2048);
        assertEquals("ERROR", bad.status());
        assertTrue(bad.output().contains("error"), bad.output());
        var thrown = runner.execute("class Main { public static void main(String[] args) { throw new IllegalStateException(\"test\"); } }", "", 2048);
        assertEquals("ERROR", thrown.status());
        assertTrue(thrown.output().contains("IllegalStateException"), thrown.output());
    }

    @Test @EnabledIfEnvironmentVariable(named = "POLYGLOTMESH_TEST_DOCKER", matches = "1")
    void capsOutputAndKeepsRootFilesystemReadOnly() {
        var capped = runner.execute("class Main { public static void main(String[] args) { System.out.print(\"x\".repeat(5000)); } }", "", 1024);
        assertEquals("OK", capped.status(), capped.error());
        assertTrue(capped.output().length() < 1100);
        assertTrue(capped.output().contains("[output truncated]"));
        var file = runner.execute("""
            import java.nio.file.*;
            class Main { public static void main(String[] args) throws Exception {
                try { Files.writeString(Path.of("/isolation-test.txt"), "test"); }
                catch (java.io.IOException ex) { System.out.println("blocked"); }
            } }
            """, "", 1024);
        assertEquals("OK", file.status(), file.error());
        assertEquals("blocked", file.output().strip());
    }

    @Test @EnabledIfEnvironmentVariable(named = "POLYGLOTMESH_TEST_DOCKER", matches = "1")
    void timeoutStopsContainerAndNextRequestWorks() {
        var timed = runner.execute("class Main { public static void main(String[] args) { while(true) {} } }", "", 1024);
        assertEquals("TIMEOUT", timed.status(), timed.error());
        var next = runner.execute("class Main { public static void main(String[] args) { System.out.println(7); } }", "", 1024);
        assertEquals("OK", next.status(), next.error());
        assertEquals("7", next.output().strip());
    }
}
