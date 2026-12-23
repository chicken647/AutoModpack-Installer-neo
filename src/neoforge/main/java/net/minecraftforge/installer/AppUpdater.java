package net.minecraftforge.installer;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.math.BigInteger;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class AppUpdater {
    private static final String RELEASE_API = "https://api.github.com/repos/chicken647/AutoModpack-Installer-neo/releases/latest";
    private static final String LAUNCHER = "AutoModpackInstaller.exe";
    private static final String PORTABLE_MARKER = ".automodpack-portable";
    private static final Pattern VERSION_PATTERN = Pattern.compile("v?(\\d+)\\.(\\d+)\\.(\\d+)(?:-([0-9A-Za-z]+(?:[.-][0-9A-Za-z]+)*))?");

    private AppUpdater() {}

    enum Distribution {
        MSI,
        PORTABLE
    }

    record Update(String version, URI downloadUri, URI releaseUri, String assetName, Distribution distribution) {}

    static Optional<Update> checkForUpdate(String currentVersion) throws IOException {
        if (isUnsupportedOperatingSystem()) {
            throw new IOException("Automatic updates are currently available only for Windows.");
        }
        try {
            parseVersion(currentVersion);
        } catch (IllegalArgumentException exception) {
            throw new IOException("This development build cannot be updated automatically.", exception);
        }

        Path javaHome = Path.of(System.getProperty("java.home")).toAbsolutePath().normalize();
        Path appRoot = applicationRoot(javaHome);
        Distribution distribution = Files.isRegularFile(appRoot.resolve(PORTABLE_MARKER))
                ? Distribution.PORTABLE
                : Distribution.MSI;
        HttpURLConnection connection = (HttpURLConnection) new URL(RELEASE_API).openConnection();
        connection.setRequestProperty("Accept", "application/vnd.github+json");
        connection.setRequestProperty("User-Agent", "AutoModpack-Installer");
        connection.setConnectTimeout(15_000);
        connection.setReadTimeout(30_000);
        try {
            int responseCode = connection.getResponseCode();
            if (responseCode != HttpURLConnection.HTTP_OK) {
                throw new IOException("GitHub release lookup returned HTTP " + responseCode);
            }
            try (InputStream input = connection.getInputStream()) {
                return parseLatestRelease(new String(input.readAllBytes(), StandardCharsets.UTF_8),
                        currentVersion, distribution);
            }
        } finally {
            connection.disconnect();
        }
    }

    static Optional<Update> parseLatestRelease(String json, String currentVersion, Distribution distribution)
            throws IOException {
        Version current;
        try {
            current = parseVersion(currentVersion);
        } catch (IllegalArgumentException exception) {
            throw new IOException("Invalid current application version", exception);
        }
        try {
            JsonObject release = JsonParser.parseString(json).getAsJsonObject();
            String tag = requiredString(release, "tag_name");
            String version = tag.startsWith("v") ? tag.substring(1) : tag;
            Version latest = parseVersion(version);
            if (compareVersions(latest, current) <= 0) {
                return Optional.empty();
            }

            String assetName = assetName(version, distribution);
            JsonArray assets = release.getAsJsonArray("assets");
            if (assets == null) {
                throw new IOException("Latest GitHub release does not contain application assets");
            }
            for (JsonElement element : assets) {
                JsonObject asset = element.getAsJsonObject();
                if (assetName.equals(requiredString(asset, "name"))) {
                    URI downloadUri = githubAssetUri(requiredString(asset, "browser_download_url"), assetName);
                    URI releaseUri = githubUri(requiredString(release, "html_url"));
                    return Optional.of(new Update(version, downloadUri, releaseUri, assetName, distribution));
                }
            }
            throw new IOException("Latest release is missing the " + assetName + " update package");
        } catch (RuntimeException exception) {
            throw new IOException("Could not read the latest GitHub release metadata", exception);
        }
    }

    static String assetName(String version, Distribution distribution) {
        return "AutoModpackInstaller-" + version
                + (distribution == Distribution.PORTABLE ? "-windows-x64.zip" : ".msi");
    }

    static int compareVersions(String first, String second) {
        return compareVersions(parseVersion(first), parseVersion(second));
    }

    private static int compareVersions(Version first, Version second) {
        for (int index = 0; index < first.numeric().size(); index++) {
            int comparison = first.numeric().get(index).compareTo(second.numeric().get(index));
            if (comparison != 0) {
                return comparison;
            }
        }
        if (first.prerelease().isEmpty() || second.prerelease().isEmpty()) {
            if (first.prerelease().isEmpty() && second.prerelease().isEmpty()) {
                return 0;
            }
            return first.prerelease().isEmpty() ? 1 : -1;
        }
        int sharedIdentifiers = Math.min(first.prerelease().size(), second.prerelease().size());
        for (int index = 0; index < sharedIdentifiers; index++) {
            String firstIdentifier = first.prerelease().get(index);
            String secondIdentifier = second.prerelease().get(index);
            boolean firstNumeric = firstIdentifier.matches("\\d+");
            boolean secondNumeric = secondIdentifier.matches("\\d+");
            int comparison;
            if (firstNumeric && secondNumeric) {
                comparison = new BigInteger(firstIdentifier).compareTo(new BigInteger(secondIdentifier));
            } else if (firstNumeric != secondNumeric) {
                comparison = firstNumeric ? -1 : 1;
            } else {
                comparison = firstIdentifier.compareTo(secondIdentifier);
            }
            if (comparison != 0) {
                return comparison;
            }
        }
        return Integer.compare(first.prerelease().size(), second.prerelease().size());
    }

    private static Version parseVersion(String value) {
        if (value == null) {
            throw new IllegalArgumentException("Version must not be null");
        }
        Matcher matcher = VERSION_PATTERN.matcher(value);
        if (!matcher.matches()) {
            throw new IllegalArgumentException("Unsupported application version: " + value);
        }
        List<BigInteger> numeric = List.of(new BigInteger(matcher.group(1)), new BigInteger(matcher.group(2)),
                new BigInteger(matcher.group(3)));
        String prerelease = matcher.group(4);
        List<String> prereleaseParts = prerelease == null ? List.of() : List.of(prerelease.split("\\."));
        return new Version(numeric, prereleaseParts);
    }

    private static String requiredString(JsonObject object, String property) throws IOException {
        JsonElement element = object.get(property);
        if (element == null || element.isJsonNull() || !element.isJsonPrimitive()) {
            throw new IOException("GitHub release metadata is missing " + property);
        }
        return element.getAsString();
    }

    private static URI githubUri(String value) throws IOException {
        try {
            URI uri = URI.create(value);
            if (!"https".equalsIgnoreCase(uri.getScheme()) || !"github.com".equalsIgnoreCase(uri.getHost())) {
                throw new IOException("GitHub release contains an untrusted download URL");
            }
            return uri;
        } catch (IllegalArgumentException exception) {
            throw new IOException("GitHub release contains an invalid URL", exception);
        }
    }

    private static URI githubAssetUri(String value, String assetName) throws IOException {
        URI uri = githubUri(value);
        String path = uri.getPath();
        if (path == null || !path.startsWith("/chicken647/AutoModpack-Installer-neo/releases/download/")
                || !path.endsWith("/" + assetName)) {
            throw new IOException("GitHub release contains an unexpected update package URL");
        }
        return uri;
    }

    static Path applicationRoot() throws IOException {
        Path javaHome = Path.of(System.getProperty("java.home")).toAbsolutePath().normalize();
        applicationRoot(javaHome);
        return javaHome.getParent();
    }

    static Distribution distribution(Path javaHome) throws IOException {
        Path appRoot = applicationRoot(javaHome);
        return Files.isRegularFile(appRoot.resolve(PORTABLE_MARKER)) ? Distribution.PORTABLE : Distribution.MSI;
    }

    private static Path applicationRoot(Path javaHome) throws IOException {
        Path appRoot = javaHome.getParent();
        if (isUnsupportedOperatingSystem() || appRoot == null || !Files.isRegularFile(appRoot.resolve(LAUNCHER))
                || !Files.isDirectory(javaHome)) {
            throw new IOException("Automatic updates are available only in the packaged Windows application.");
        }
        return appRoot;
    }

    static void downloadAndLaunch(Update update, Path appRoot, long applicationPid) throws IOException {
        Path download = download(update);
        Path script = Files.createTempFile("automodpack-updater-", ".ps1");
        try {
            Files.writeString(script, updateScript(update, appRoot, applicationPid, download, script),
                    StandardCharsets.UTF_8);
            new ProcessBuilder("powershell.exe", "-NoProfile", "-ExecutionPolicy", "Bypass", "-STA",
                    "-File", script.toString()).start();
        } catch (IOException exception) {
            Files.deleteIfExists(download);
            Files.deleteIfExists(script);
            throw exception;
        }
    }

    private static Path download(Update update) throws IOException {
        URL url = update.downloadUri().toURL();
        HttpURLConnection connection = (HttpURLConnection) url.openConnection();
        connection.setRequestProperty("User-Agent", "AutoModpack-Installer");
        connection.setConnectTimeout(15_000);
        connection.setReadTimeout(120_000);
        Path result = Files.createTempFile("automodpack-update-", update.distribution() == Distribution.PORTABLE
                ? ".zip"
                : ".msi");
        try {
            int responseCode = connection.getResponseCode();
            if (responseCode != HttpURLConnection.HTTP_OK) {
                throw new IOException("Update download returned HTTP " + responseCode);
            }
            try (InputStream input = connection.getInputStream(); OutputStream output = Files.newOutputStream(result)) {
                input.transferTo(output);
            }
            return result;
        } catch (IOException exception) {
            Files.deleteIfExists(result);
            throw exception;
        } finally {
            connection.disconnect();
        }
    }

    static String updateScript(Update update, Path appRoot, long applicationPid, Path download, Path script) {
        String root = powershellQuote(appRoot.toAbsolutePath().normalize().toString());
        String installer = powershellQuote(download.toAbsolutePath().normalize().toString());
        String launcher = powershellQuote(appRoot.resolve(LAUNCHER).toAbsolutePath().normalize().toString());
        String scriptPath = powershellQuote(script.toAbsolutePath().normalize().toString());
        StringBuilder contents = new StringBuilder()
                .append("param([switch]$Elevated)\n")
                .append("$ErrorActionPreference = 'Stop'\n")
                .append("$applicationPid = ").append(applicationPid).append("\n")
                .append("$appRoot = '").append(root).append("'\n")
                .append("$download = '").append(installer).append("'\n")
                .append("$launcher = '").append(launcher).append("'\n")
                .append("$stage = Join-Path $env:TEMP ('automodpack-update-' + $PID)\n")
                .append("try {\n")
                .append("    while (Get-Process -Id $applicationPid -ErrorAction SilentlyContinue) { Start-Sleep -Milliseconds 500 }\n");
        if (update.distribution() == Distribution.MSI) {
            contents.append("    $arguments = '/i \"' + $download + '\" /passive /norestart'\n")
                    .append("    $result = Start-Process -FilePath 'msiexec.exe' -ArgumentList $arguments "
                            + "-Verb RunAs -Wait -PassThru\n")
                    .append("    if ($result.ExitCode -ne 0 -and $result.ExitCode -ne 3010) { throw ('MSI installer exited with code ' + $result.ExitCode) }\n")
                    .append("    Start-Process -FilePath $launcher -WorkingDirectory $appRoot\n");
        } else {
            contents.append("    if (-not $Elevated) {\n")
                    .append("        try {\n")
                    .append("            $probe = Join-Path $appRoot '.automodpack-update-write-test'\n")
                    .append("            [System.IO.File]::WriteAllText($probe, '')\n")
                    .append("            Remove-Item -LiteralPath $probe -Force\n")
                    .append("        } catch {\n")
                    .append("            $elevatedArguments = '-NoProfile -ExecutionPolicy Bypass -STA -File \"")
                    .append(scriptPath).append("\" -Elevated'\n")
                    .append("            $result = Start-Process -FilePath 'powershell.exe' -ArgumentList $elevatedArguments "
                            + "-Verb RunAs -Wait -PassThru\n")
                    .append("            if ($result.ExitCode -ne 0) { throw ('Elevated updater exited with code ' + $result.ExitCode) }\n")
                    .append("            exit 0\n")
                    .append("        }\n")
                    .append("    }\n")
                    .append("    New-Item -ItemType Directory -Force -Path $stage | Out-Null\n")
                    .append("    Expand-Archive -LiteralPath $download -DestinationPath $stage -Force\n")
                    .append("    Get-ChildItem -LiteralPath $stage -Force | Copy-Item -Destination $appRoot -Recurse -Force\n")
                    .append("    Start-Process -FilePath $launcher -WorkingDirectory $appRoot\n");
        }
        return contents.append("} catch {\n")
                .append("    Add-Type -AssemblyName System.Windows.Forms\n")
                .append("    [System.Windows.Forms.MessageBox]::Show(('The application update failed: ' + "
                        + "$_.Exception.Message), 'Update failed') | Out-Null\n")
                .append("    exit 1\n")
                .append("} finally {\n")
                .append("    if (Test-Path -LiteralPath $download) { Remove-Item -LiteralPath $download -Force -ErrorAction SilentlyContinue }\n")
                .append("    if (Test-Path -LiteralPath $stage) { Remove-Item -LiteralPath $stage -Recurse -Force -ErrorAction SilentlyContinue }\n")
                .append("    if (Test-Path -LiteralPath $PSCommandPath) { Remove-Item -LiteralPath $PSCommandPath -Force -ErrorAction SilentlyContinue }\n")
                .append("}\n")
                .toString();
    }

    private static String powershellQuote(String value) {
        return value.replace("'", "''");
    }

    private static boolean isUnsupportedOperatingSystem() {
        return !System.getProperty("os.name", "").toLowerCase().contains("win");
    }

    private record Version(List<BigInteger> numeric, List<String> prerelease) {}
}