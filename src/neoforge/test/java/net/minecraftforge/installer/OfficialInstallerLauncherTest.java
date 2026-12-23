package net.minecraftforge.installer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class OfficialInstallerLauncherTest {
    @TempDir
    Path temporaryDirectory;

    @Test
    void rejectsUntrustedVersionBeforeOpeningConnection() {
        assertThrows(IllegalArgumentException.class,
                () -> OfficialInstallerLauncher.download("1.21.1/../../internal-resource"));
    }

    @Test
    void prefersJavaFromBundledRuntime() throws Exception {
        Path runtime = Files.createTempDirectory("installer-runtime");
        Path bundledJava = createJava(runtime.resolve("bin"));
        Path pathJava = createJava(Files.createTempDirectory("path-java"));

        assertEquals(bundledJava.toAbsolutePath().normalize(),
                OfficialInstallerLauncher.resolveJavaExecutable(runtime, Files.createTempDirectory("jabba-home"),
                        pathJava.getParent().toString()));
    }

    @Test
    void fallsBackToJdkInstalledWithJabbaBeforeSearchingPath() throws Exception {
        Path runtime = Files.createTempDirectory("missing-runtime");
        Path jabbaHome = Files.createTempDirectory("jabba-home");
        Path jabbaJava = createJava(jabbaHome.resolve("jdk/microsoft@25.0.3/bin"));
        Path pathJava = createJava(Files.createTempDirectory("path-java"));

        assertEquals(jabbaJava.toAbsolutePath().normalize(),
                OfficialInstallerLauncher.resolveJavaExecutable(runtime, jabbaHome, pathJava.getParent().toString()));
    }

    @Test
    void fallsBackToJavaOnPathWhenBundledRuntimeIsMissing() throws Exception {
        Path runtime = Files.createTempDirectory("missing-runtime");
        Path jabbaHome = Files.createTempDirectory("jabba-home");
        Path pathDirectory = Files.createTempDirectory("path-java");
        Path pathJava = createJava(pathDirectory);

        assertEquals(pathJava.toAbsolutePath().normalize(),
                OfficialInstallerLauncher.resolveJavaExecutable(runtime, jabbaHome, pathDirectory.toString()));
    }

    @Test
    void reportsHelpfulErrorWhenJavaIsUnavailable() throws Exception {
        Path runtime = Files.createTempDirectory("missing-runtime");
        Path jabbaHome = Files.createTempDirectory("jabba-home");
        IOException exception = assertThrows(IOException.class,
                () -> OfficialInstallerLauncher.resolveJavaExecutable(runtime, jabbaHome, ""));

        assertTrue(exception.getMessage().contains("on PATH"));
    }

    @Test
    void usesInstallationTargetAsWorkingDirectory() throws Exception {
        Path target = temporaryDirectory.resolve("server").resolve("nested");

        ProcessBuilder builder = OfficialInstallerLauncher.createProcessBuilder(
                temporaryDirectory.resolve("installer.jar").toFile(), "--installServer", target.toFile(),
                temporaryDirectory.resolve("java.exe"));

        assertEquals(target.toFile(), builder.directory());
        assertTrue(Files.isDirectory(target));
    }

    private static Path createJava(Path directory) throws IOException {
        Files.createDirectories(directory);
        String executable = System.getProperty("os.name", "").toLowerCase().contains("win")
                ? "java.exe" : "java";
        return Files.createFile(directory.resolve(executable));
    }
}
