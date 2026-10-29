package com.lumawing.gradle;

import org.junit.*;
import org.junit.rules.TemporaryFolder;
import java.nio.file.*;
import java.util.*;
import static org.junit.Assert.*;

public class WingReleaseClientTest {
    @Rule public TemporaryFolder temp = new TemporaryFolder();
    Path repo, state;
    static final List<String> ANDROID = List.of("8.10.1:36:24");
    static Map<String, Object> compatibility() { return Map.of("gradle", List.of("8.11.1"), "agp", List.of("8.10.1"), "java", List.of(17), "compileSdkMin", 36, "minSdkMin", 24); }
    @Before public void setup() throws Exception { repo = temp.newFolder("maven").toPath(); state = temp.newFolder("state").toPath(); }
    static void put(Path root, String path, byte[] data) throws Exception { Path p = root.resolve(path); Files.createDirectories(p.getParent()); Files.write(p, data); }
    static String release(Path repo, String version) throws Exception {
        List<String> paths = new ArrayList<>();
        for (String module : List.of("wing-api", "wing-core", "wing-adapter-firebase", "wing-adapter-appsflyer", "wing-adapter-topon", "wingsdk"))
            for (String ext : List.of("aar", "pom", "module")) paths.add("com/lumawing/"+module+"/"+version+"/"+module+"-"+version+"."+ext);
        for (String module : List.of("repositories", "wing-gradle-plugin")) for (String ext : List.of("jar", "pom", "module")) paths.add("com/lumawing/"+module+"/"+version+"/"+module+"-"+version+"."+ext);
        for (String id : List.of("sdk", "repositories")) paths.add("com/lumawing/"+id+"/com.lumawing."+id+".gradle.plugin/"+version+"/com.lumawing."+id+".gradle.plugin-"+version+".pom");
        List<Object> artifacts = new ArrayList<>();
        for (String path : paths) { byte[] data = path.getBytes(); put(repo, path, data); artifacts.add(Map.of("path", path, "sha256", WingReleaseClient.sha(data), "size", data.length)); }
        byte[] bytes = WingReleaseClient.json(Map.of("schema", 1, "version", version, "compatibility", compatibility(), "artifacts", artifacts));
        put(repo, "wing/releases/"+version+".json", bytes);
        return WingReleaseClient.sha(bytes);
    }
    static Map<String, Object> entry(String version, boolean recommended) { return Map.of("version", version, "recommended", recommended, "compatibility", compatibility(), "manifestSha256", "a".repeat(64)); }
    void index(Object... entries) throws Exception { put(repo, "wing/releases/stable.json", WingReleaseClient.json(Map.of("schema", 1, "releases", List.of(entries)))); }
    WingReleaseClient client(boolean offline) throws Exception { return new WingReleaseClient(repo.toUri().toString(), state, offline); }
    @Test public void selectsOnlyHighestCompatibleRecommendedStableSameMajor() throws Exception {
        index(entry("1.0.2", true), entry("1.0.10", true), entry("1.1.0-rc.1", true), entry("1.2.0", false), entry("2.0.0", true));
        assertEquals("1.0.10", client(false).recommended("1.0.1", "8.11.1", 17, ANDROID, 2000).get("version"));
        assertNull(client(false).recommended("1.0.10", "8.11.1", 17, ANDROID, 2000));
    }
    @Test public void rejectsIncompatibleOrMissingToolchain() throws Exception {
        index(entry("1.0.2", true));
        assertNull(client(false).recommended("1.0.1", "9.0", 17, ANDROID, 2000));
        assertNull(client(false).recommended("1.0.1", "8.11.1", 21, ANDROID, 2000));
        assertNull(client(false).recommended("1.0.1", "8.11.1", 17, List.of("8.10.1:35:24"), 2000));
        assertNull(client(false).recommended("1.0.1", "8.11.1", 17, List.of(), 2000));
    }
    @Test public void duplicateVersionsAndUnknownSchemaFail() throws Exception {
        index(entry("1.0.2", true), entry("1.0.2", false));
        assertThrows(Exception.class, () -> client(false).recommended("1.0.1", "8.11.1", 17, ANDROID, 2000));
        put(repo, "wing/releases/stable.json", WingReleaseClient.json(Map.of("schema", 99, "releases", List.of())));
        assertThrows(Exception.class, () -> client(false).recommended("1.0.1", "8.11.1", 17, ANDROID, 2000));
    }
    @Test public void verifiedReleaseCanBeUsedOffline() throws Exception {
        String hash = release(repo, "1.0.2");
        client(false).verifyRelease("1.0.2", hash, "8.11.1", 17, ANDROID);
        assertEquals("1.0.2", client(true).verifyRelease("1.0.2", hash, "8.11.1", 17, ANDROID).get("version"));
    }
    @Test public void checksumMissingArtifactAndOfflineCacheMissFail() throws Exception {
        String hash = release(repo, "1.0.2");
        assertThrows(Exception.class, () -> client(false).verifyRelease("1.0.2", "b".repeat(64), "8.11.1", 17, ANDROID));
        Path aar = repo.resolve("com/lumawing/wingsdk/1.0.2/wingsdk-1.0.2.aar"); Files.writeString(aar,"bad");
        assertThrows(Exception.class, () -> client(false).verifyRelease("1.0.2", hash, "8.11.1", 17, ANDROID));
        Files.delete(aar);
        assertThrows(Exception.class, () -> client(false).verifyRelease("1.0.2", hash, "8.11.1", 17, ANDROID));
        assertThrows(Exception.class, () -> client(true).verifyRelease("1.0.2", hash, "8.11.1", 17, ANDROID));
    }
    @Test public void incompleteManifestCannotApproveAnEmptyRelease() throws Exception {
        put(repo, "wing/releases/1.0.2.json", WingReleaseClient.json(Map.of("schema", 1,"version","1.0.2", "compatibility",compatibility(), "artifacts",List.of())));
        assertThrows(Exception.class, () -> client(false).verifyRelease("1.0.2", null, "8.11.1", 17, ANDROID));
    }
    @Test public void pinEditPreservesOtherSettingsAndLineEndings() throws Exception {
        Path props = temp.getRoot().toPath().resolve("gradle.properties"), history = state.resolve("previous.json");
        byte[] original = "# comment\r\nwingSdkVersion = 1.0.1\r\nandroid.useAndroidX=true\r\n".getBytes(); Files.write(props, original);
        WingReleaseClient.switchPin(props, original, "1.0.1", "1.0.2", history);
        assertEquals(new String(original).replace("1.0.1", "1.0.2"), Files.readString(props));
        assertEquals("1.0.1", WingReleaseClient.parseObject(Files.readAllBytes(history)).get("from"));
        WingReleaseClient.switchPin(props, Files.readAllBytes(props), "1.0.2", "1.0.1", history);
        assertArrayEquals(original, Files.readAllBytes(props));
    }
    @Test public void duplicatesDynamicPinsAndConcurrentEditsAreRejected() throws Exception {
        Path props = temp.getRoot().toPath().resolve("gradle.properties");
        Files.writeString(props,"wingSdkVersion=1.0.1\nwingSdkVersion=1.0.2\n"); assertThrows(Exception.class, () -> WingReleaseClient.pin(props));
        Files.writeString(props,"wingSdkVersion=1.+\n"); assertThrows(Exception.class, () -> WingReleaseClient.pin(props));
        byte[] old = "wingSdkVersion=1.0.1\n".getBytes(); Files.write(props, old); Files.writeString(props,"wingSdkVersion=1.0.1\nx=2\n");
        assertThrows(Exception.class, () -> WingReleaseClient.switchPin(props, old, "1.0.1", "1.0.2", state.resolve("previous.json")));
        assertEquals("1.0.1", WingReleaseClient.pin(props));
    }
    @Test public void insecureRepositoriesAreRejected() {
        assertThrows(Exception.class, () -> new WingReleaseClient("http://example.com", state, false));
        assertThrows(Exception.class, () -> new WingReleaseClient("https://user:password@example.com", state, false));
    }
}
