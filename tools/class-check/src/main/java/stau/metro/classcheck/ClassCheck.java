package stau.metro.classcheck;

import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.stream.Stream;

/// Makes the JVM verify every class of the plugin with the classes of each IDE, without starting one:
/// `ClassCheck <plugin jar> <IDE directory>...`. It ends with exit code 1 if an IDE rejects a class.
///
/// The one ZIP that is published is compiled against 2026.2, and also runs in 2026.3. The class files say which class
/// the two values of a conditional have in common, as the compiler, or the instrumentation of the IntelliJ Platform
/// Gradle plugin, found it in 2026.2. When a class of the platform extends another one in 2026.3, the JVM rejects the
/// whole class (`VerifyError`), and the metrics that need it fail. The tests of 2026.3 do not see it, because they
/// compile the plugin against 2026.3, and the Plugin Verifier does not look at it.
public final class ClassCheck {
    private static final String OWN = "stau/";
    private static final String CLASS = ".class";

    private ClassCheck() {
    }

    public static void main(String[] args) throws IOException {
        if (args.length < 2) {
            System.err.println("Usage: ClassCheck <plugin jar> <IDE directory>...");
            System.exit(2);
        }
        final Path plugin = Path.of(args[0]);
        final List<String> classes = classesOf(plugin);
        if (classes.isEmpty()) {
            System.err.println("No class of the plugin in " + plugin);
            System.exit(2);
        }
        boolean rejected = false;
        for (final String ide : List.of(args).subList(1, args.length)) {
            rejected |= !check(plugin, classes, Path.of(ide));
        }
        System.exit(rejected ? 1 : 0);
    }

    private static List<String> classesOf(Path plugin) throws IOException {
        try (JarFile jar = new JarFile(plugin.toFile())) {
            return jar.stream().map(JarEntry::getName).filter(name -> name.startsWith(OWN) && name.endsWith(CLASS))
                    .map(name -> name.substring(0, name.length() - CLASS.length()).replace('/', '.')).sorted().toList();
        }
    }

    private static boolean check(Path plugin, List<String> classes, Path ide) throws IOException {
        final List<URL> path = new ArrayList<>();
        path.add(plugin.toUri().toURL());
        for (final Path jar : jarsOf(ide)) {
            path.add(jar.toUri().toURL());
        }
        final List<String> rejected = new ArrayList<>();
        int missing = 0;
        try (URLClassLoader loader =
                     new URLClassLoader(path.toArray(URL[]::new), ClassLoader.getPlatformClassLoader())) {
            for (final String name : classes) {
                try {
                    // Asking for the methods links the class, which verifies it, and does not run any of its code
                    Class.forName(name, false, loader).getDeclaredMethods();
                } catch (NoClassDefFoundError e) {
                    // Of an optional dependency that this IDE does not have, such as the charts in Android Studio.
                    // A missing class of another kind is a problem that the Plugin Verifier reports
                    missing++;
                } catch (ClassNotFoundException | LinkageError e) {
                    rejected.add(name + ": " + e);
                }
            }
        }
        System.out.println(nameOf(ide) + ": " + (classes.size() - missing - rejected.size()) + " classes accepted, "
                + missing + " of a dependency that it does not have, " + rejected.size() + " rejected");
        rejected.forEach(System.err::println);
        if (missing == classes.size()) {
            System.err.println("No class could be checked. Is " + ide + " the directory of an IDE?");
            return false;
        }
        return rejected.isEmpty();
    }

    /// The jars that the IDE loads: not those of the compilers that it runs as another process, such as `kotlinc`, which
    /// have their own copy of the same classes.
    private static List<Path> jarsOf(Path ide) throws IOException {
        final Path root = Files.isDirectory(ide.resolve("lib")) ? ide : ide.resolve("Contents");
        final List<Path> jars = new ArrayList<>(jarsIn(root.resolve("lib")));
        try (Stream<Path> plugins = Files.list(root.resolve("plugins"))) {
            for (final Path directory : plugins.sorted().toList()) {
                jars.addAll(jarsIn(directory.resolve("lib")));
            }
        }
        return jars;
    }

    private static List<Path> jarsIn(Path directory) throws IOException {
        if (!Files.isDirectory(directory)) {
            return List.of();
        }
        try (Stream<Path> files = Files.walk(directory)) {
            return files.filter(file -> file.toString().endsWith(".jar")
                    && !directory.relativize(file).startsWith("jps")).sorted().toList();
        }
    }

    private static String nameOf(Path ide) throws IOException {
        for (final String file : new String[]{"build.txt", "Resources/build.txt", "Contents/Resources/build.txt"}) {
            if (Files.exists(ide.resolve(file))) {
                return Files.readString(ide.resolve(file)).strip();
            }
        }
        return ide.toString();
    }
}
