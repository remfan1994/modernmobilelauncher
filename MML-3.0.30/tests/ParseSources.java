import com.sun.source.util.JavacTask;
import javax.tools.*;
import java.util.*;
import java.nio.file.*;
import java.util.stream.Collectors;
public final class ParseSources {
    public static void main(String[] args) throws Exception {
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        DiagnosticCollector<JavaFileObject> diagnostics = new DiagnosticCollector<>();
        try (StandardJavaFileManager manager = compiler.getStandardFileManager(diagnostics, null, null)) {
            List<java.io.File> files;
            try (java.util.stream.Stream<Path> paths = Files.walk(Paths.get(args[0]))) {
                files = paths.filter(p -> p.toString().endsWith(".java")).map(Path::toFile).collect(Collectors.toList());
            }
            JavacTask task = (JavacTask) compiler.getTask(null, manager, diagnostics, Arrays.asList("-proc:none", "--release", "8"), null, manager.getJavaFileObjectsFromFiles(files));
            task.parse();
            for (Diagnostic<?> d : diagnostics.getDiagnostics()) {
                if (d.getKind() == Diagnostic.Kind.ERROR) throw new AssertionError(d.toString());
            }
            System.out.println("PASS: Java 8 syntax parse of " + files.size() + " production Java files (not Android API compilation).");
        }
    }
}
