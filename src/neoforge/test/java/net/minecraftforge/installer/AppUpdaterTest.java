package net.minecraftforge.installer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AppUpdaterTest {
    @TempDir
    Path temporaryDirectory;

    @Test
    void selectsTheMatchingPackageForEachDistribution() throws Exception {
        String metadata = release("1.2.0",
                asset("AutoModpackInstaller-1.2.0.msi"),
                asset("AutoModpackInstaller-1.2.0-windows-x64.zip"));

        AppUpdater.Update msi = AppUpdater.parseLatestRelease(metadata, "1.1.0", AppUpdater.Distribution.MSI)
                .orElseThrow();
        AppUpdater.Update portable = AppUpdater.parseLatestRelease(metadata, "1.1.0", AppUpdater.Distribution.PORTABLE)
                .orElseThrow();

        assertEquals("AutoModpackInstaller-1.2.0.msi", msi.assetName());
        assertEquals("AutoModpackInstaller-1.2.0-windows-x64.zip", portable.assetName());
        assertEquals("https://github.com/chicken647/AutoModpack-Installer-neo/releases/download/v1.2.0/"
                + "AutoModpackInstaller-1.2.0.msi", msi.downloadUri().toString());
    }

    @Test
    void doesNotOfferAnUpdateForTheCurrentVersion() throws Exception {
        assertFalse(AppUpdater.parseLatestRelease(release("1.2.0"), "1.2.0", AppUpdater.Distribution.MSI)
                .isPresent());
    }

    @Test
    void comparesNumericAndPrereleaseVersions() {
        assertTrue(AppUpdater.compareVersions("1.10.0", "1.9.9") > 0);
        assertTrue(AppUpdater.compareVersions("1.2.3", "1.2.3-rc.2") > 0);
        assertTrue(AppUpdater.compareVersions("1.2.3-rc.10", "1.2.3-rc.2") > 0);
        assertEquals(0, AppUpdater.compareVersions("v1.2.3", "1.2.3"));
    }

    @Test
    void rejectsReleaseAssetsOutsideGithub() {
        String metadata = "{\"tag_name\":\"v1.2.0\","
                + "\"html_url\":\"https://github.com/chicken647/AutoModpack-Installer-neo/releases/tag/v1.2.0\","
                + "\"assets\":[{\"name\":\"AutoModpackInstaller-1.2.0.msi\","
                + "\"browser_download_url\":\"https://example.com/update.msi\"}]}";

        IOException exception = assertThrows(IOException.class, () -> AppUpdater.parseLatestRelease(
                metadata, "1.1.0", AppUpdater.Distribution.MSI));

        assertTrue(exception.getMessage().contains("untrusted"));
    }

    @Test
    void portableUpdateScriptWaitsForExitAndExtractsTheArchive() {
        AppUpdater.Update update = new AppUpdater.Update("1.2.0", URI.create("https://github.com/update.zip"),
                URI.create("https://github.com/release"), "update.zip", AppUpdater.Distribution.PORTABLE);
        String script = AppUpdater.updateScript(update, Path.of("C:\\portable"), 42,
                Path.of("C:\\temp\\update.zip"), Path.of("C:\\temp\\update.ps1"));

        assertTrue(script.contains("Get-Process -Id $applicationPid"));
        assertTrue(script.contains("Expand-Archive"));
        assertTrue(script.contains("Start-Process -FilePath $launcher"));
        assertFalse(script.contains("msiexec.exe"));
    }

    @Test
    void msiUpdateScriptRunsTheElevatedInstallerAfterTheAppExits() {
        AppUpdater.Update update = new AppUpdater.Update("1.2.0", URI.create("https://github.com/update.msi"),
                URI.create("https://github.com/release"), "update.msi", AppUpdater.Distribution.MSI);
        String script = AppUpdater.updateScript(update, Path.of("C:\\Program Files\\AutoModpackInstaller"), 42,
                Path.of("C:\\temp\\update.msi"), Path.of("C:\\temp\\update.ps1"));

        assertTrue(script.contains("while (Get-Process -Id $applicationPid"));
        assertTrue(script.contains("Start-Process -FilePath 'msiexec.exe'"));
        assertTrue(script.contains("-Verb RunAs"));
        assertTrue(script.contains("Start-Process -FilePath $launcher"));
    }

    @Test
    void detectsPortableAppImageMarker() throws Exception {
        Path appRoot = Files.createDirectory(temporaryDirectory.resolve("portable"));
        Path javaHome = Files.createDirectory(appRoot.resolve("runtime"));
        Files.createFile(appRoot.resolve("AutoModpackInstaller.exe"));
        Files.createFile(appRoot.resolve(".automodpack-portable"));

        String originalOsName = System.getProperty("os.name");
        try {
            System.setProperty("os.name", "Linux");
            assertEquals(AppUpdater.Distribution.PORTABLE, AppUpdater.distribution(javaHome));
        } finally {
            if (originalOsName == null) {
                System.clearProperty("os.name");
            } else {
                System.setProperty("os.name", originalOsName);
            }
        }
    }

    private static String release(String version, String... assets) {
        return "{\"tag_name\":\"v" + version + "\","
                + "\"html_url\":\"https://github.com/chicken647/AutoModpack-Installer-neo/releases/tag/v"
                + version + "\",\"assets\":[" + String.join(",", assets) + "]}";
    }

    private static String asset(String name) {
        return "{\"name\":\"" + name + "\",\"browser_download_url\":"
                + "\"https://github.com/chicken647/AutoModpack-Installer-neo/releases/download/v1.2.0/"
                + name + "\"}";
    }
}