package net.minecraftforge.installer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class NeoForgeVersionApiTest {
    @TempDir
    Path temporaryDirectory;

    @Test
    void parsesAndSortsVersions() {
        List<String> versions = NeoForgeVersionApi.parseVersions(
                "<metadata><versioning><versions><version>1.20.1-1.0.0</version>"
                        + "<version>1.21.1-2.0.0</version>"
                        + "<version>1.21.1-10.0.0</version></versions></versioning></metadata>");

        assertEquals(List.of("1.21.1-10.0.0", "1.21.1-2.0.0", "1.20.1-1.0.0"), versions);
    }

    @Test
    void sortsMultiDigitNeoForgeBuildNumbersNumerically() {
        List<String> versions = NeoForgeVersionApi.parseVersions(
                "<metadata><versioning><versions><version>26.3.0.99</version>"
                        + "<version>26.3.0.100</version></versions></versioning></metadata>");

        assertEquals(List.of("26.3.0.100", "26.3.0.99"), versions);
    }

    @Test
    void handlesMissingVersionBlock() {
        assertTrue(NeoForgeVersionApi.parseVersions("<metadata/>").isEmpty());
    }

    @Test
    void buildsInstallerUrl() {
        assertEquals("https://maven.neoforged.net/releases/net/neoforged/neoforge/1.21.1-2.0.0/neoforge-1.21.1-2.0.0-installer.jar",
                NeoForgeVersionApi.installerUrl("1.21.1-2.0.0"));
    }

    @Test
    void rejectsVersionThatCouldEscapeInstallerPath() {
        assertThrows(IllegalArgumentException.class,
                () -> NeoForgeVersionApi.installerUrl("1.21.1/../../malicious"));
    }

    @Test
    void readsMinecraftVersionFromInstallerProfile() throws Exception {
        Path installer = createInstaller("install_profile.json", "{\"minecraft\":\"1.21.1\"}");

        assertEquals("1.21.1", NeoForgeVersionApi.minecraftVersion(installer.toFile()));
    }

    @Test
    void rejectsInstallerWithoutMinecraftVersionMetadata() throws Exception {
        Path installer = createInstaller("install_profile.json", "{\"profile\":\"NeoForge\"}");

        IOException exception = assertThrows(IOException.class,
                () -> NeoForgeVersionApi.minecraftVersion(installer.toFile()));

        assertTrue(exception.getMessage().contains("Minecraft version"));
    }

    @Test
    void rejectsInstallerWithoutProfile() throws Exception {
        Path installer = createInstaller("version.json", "{}");

        IOException exception = assertThrows(IOException.class,
                () -> NeoForgeVersionApi.minecraftVersion(installer.toFile()));

        assertTrue(exception.getMessage().contains("install_profile.json"));
    }

    private Path createInstaller(String entryName, String contents) throws Exception {
        Path installer = temporaryDirectory.resolve("installer.jar");
        try (ZipOutputStream output = new ZipOutputStream(java.nio.file.Files.newOutputStream(installer))) {
            output.putNextEntry(new ZipEntry(entryName));
            output.write(contents.getBytes(StandardCharsets.UTF_8));
            output.closeEntry();
        }
        return installer;
    }
}
