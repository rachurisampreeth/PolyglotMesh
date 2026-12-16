import com.sun.source.tree.ClassTree;
import com.sun.source.tree.CompilationUnitTree;
import com.sun.source.util.JavacTask;
import java.lang.reflect.Modifier;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import javax.tools.Diagnostic;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaFileObject;
import javax.tools.ToolProvider;

/** Trusted helper, executed only inside the disposable Java container. */
public class EntryCompiler {
    public static void main(String[] args) throws Exception {
        Path workspace = Path.of(args[0]);
        Path submitted = workspace.resolve("Program.java");
        Path classes = Files.createDirectory(workspace.resolve("classes"));
        Path sources = Files.createDirectory(workspace.resolve("sources"));
        var compiler = ToolProvider.getSystemJavaCompiler();
        var diagnostics = new DiagnosticCollector<JavaFileObject>();
        List<String> typeNames = new ArrayList<>();
        String publicType = null;
        String packagePrefix;

        // Use the actual Java parser, not regexes that can match comments or strings.
        try (var files = compiler.getStandardFileManager(diagnostics, null, StandardCharsets.UTF_8)) {
            var task = (JavacTask) compiler.getTask(null, files, diagnostics,
                List.of("-proc:none", "--release", "21"), null,
                files.getJavaFileObjects(submitted.toFile()));
            CompilationUnitTree unit = task.parse().iterator().next();
            if (diagnostics.getDiagnostics().stream().anyMatch(d -> d.getKind() == Diagnostic.Kind.ERROR)) {
                diagnostics.getDiagnostics().forEach(System.err::println);
                System.exit(1);
            }
            packagePrefix = unit.getPackageName() == null ? "" : unit.getPackageName() + ".";
            for (var declaration : unit.getTypeDecls()) {
                if (declaration instanceof ClassTree type) {
                    String name = type.getSimpleName().toString();
                    typeNames.add(name);
                    if (type.getModifiers().getFlags().contains(javax.lang.model.element.Modifier.PUBLIC)) {
                        if (publicType != null) fail("Only one public top-level type is allowed in a single Java source file.");
                        publicType = name;
                    }
                }
            }
        }
        if (typeNames.isEmpty()) fail("No top-level Java type found. Submit a class with public static void main(String[] args).");

        // javac requires the source filename to match its public top-level type.
        Path namedSource = sources.resolve((publicType != null ? publicType : typeNames.getFirst()) + ".java");
        Files.copy(submitted, namedSource);
        int status = compiler.run(null, System.out, System.err, "-proc:none", "--release", "21",
            "-encoding", "UTF-8", "-classpath", classes.toString(), "-d", classes.toString(), namedSource.toString());
        if (status != 0) System.exit(status);

        List<String> candidates = new ArrayList<>();
        // Inspect the compiled classes without running their static initializers.
        // Do not use the helper's classpath to resolve submitted types.
        try (var loader = new URLClassLoader(new java.net.URL[]{classes.toUri().toURL()}, ClassLoader.getPlatformClassLoader())) {
            for (String type : typeNames) {
                Class<?> klass = Class.forName(packagePrefix + type, false, loader);
                // A class can inherit a public main method, just as the JVM launcher allows.
                try {
                    var method = klass.getMethod("main", String[].class);
                    if (Modifier.isStatic(method.getModifiers()) && method.getReturnType() == void.class) {
                        candidates.add(packagePrefix + type);
                    }
                } catch (NoSuchMethodException ignored) { }
            }
        }
        if (candidates.isEmpty()) fail("No entry point found. Declare public static void main(String[] args) in a top-level type.");
        String preferred = packagePrefix + "Main";
        String entry;
        if (candidates.contains(preferred)) entry = preferred;
        else if (candidates.size() == 1) entry = candidates.getFirst();
        else {
            fail("Multiple main classes: " + String.join(", ", candidates) + ". Name the intended entry class Main or keep only one entry point.");
            return;
        }
        Files.writeString(workspace.resolve("entrypoint"), entry + "\n", StandardCharsets.UTF_8);
    }

    private static void fail(String message) {
        System.err.println("Java entry point error: " + message);
        System.exit(1);
    }
}
