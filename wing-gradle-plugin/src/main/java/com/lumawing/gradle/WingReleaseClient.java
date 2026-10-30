package com.lumawing.gradle;

import groovy.json.JsonOutput;
import groovy.json.JsonSlurper;
import java.io.*;
import java.net.URI;
import java.net.http.*;
import java.nio.channels.FileChannel;
import java.nio.file.*;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.regex.*;

/** Release metadata and downloads only. Never loads downloaded code or changes the toolchain. */
public final class WingReleaseClient {
    private static final Pattern VERSION = Pattern.compile("(0|[1-9][0-9]*)\\.(0|[1-9][0-9]*)\\.(0|[1-9][0-9]*)(?:-rc\\.[1-9][0-9]*)?");
    private static final Pattern PIN = Pattern.compile("(?m)^(\\s*wingSdkVersion\\s*[=:]\\s*)([^\\r\\n]*)(\\r?)$");
    private static final List<String> MODULES = List.of("wing-api", "wing-core", "wing-adapter-firebase", "wing-adapter-appsflyer", "wing-adapter-topon", "wingsdk");
    private final URI repository;
    private final Path cache;
    private final boolean offline;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).followRedirects(HttpClient.Redirect.NEVER).build();

    public WingReleaseClient(String address, Path state, boolean offline) throws Exception {
        repository = URI.create(address.endsWith("/") ? address : address + "/");
        if (!Set.of("https", "file").contains(repository.getScheme()) || repository.getUserInfo() != null || repository.getQuery() != null || repository.getFragment() != null)
            throw new IOException("Wing release repository requires HTTPS without embedded credentials.");
        cache = state.resolve("releases").resolve(sha(repository.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        this.offline = offline;
    }
    public static String sha(byte[] bytes) throws Exception { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)); }
    @SuppressWarnings("unchecked")
    public static Map<String, Object> parseObject(byte[] bytes) throws IOException {
        try {
            Object result = new JsonSlurper().parseText(new String(bytes, java.nio.charset.StandardCharsets.UTF_8));
            if (!(result instanceof Map)) throw new IOException("Expected a JSON object.");
            return (Map<String, Object>) result;
        } catch (RuntimeException e) { throw new IOException("Invalid Wing release metadata.", e); }
    }
    public static byte[] json(Object value) { return (JsonOutput.prettyPrint(JsonOutput.toJson(value)) + "\n").getBytes(java.nio.charset.StandardCharsets.UTF_8); }
    private byte[] fetch(String path, long timeout, int limit) throws Exception {
        if (offline) throw new IOException("Offline: release metadata is unavailable.");
        byte[] bytes;
        if (repository.getScheme().equals("file")) {
            try (var stream = Files.newInputStream(Path.of(repository.resolve(path)))) { bytes = stream.readNBytes(limit + 1); }
        } else {
            var request = HttpRequest.newBuilder(repository.resolve(path)).timeout(Duration.ofMillis(timeout)).GET().build();
            var future = http.sendAsync(request, HttpResponse.BodyHandlers.ofByteArray());
            try {
                var response = future.get(timeout, TimeUnit.MILLISECONDS);
                if (response.statusCode() != 200) throw new IOException("Wing release HTTP " + response.statusCode() + " for " + path);
                bytes = response.body();
            } finally { if (!future.isDone()) future.cancel(true); }
        }
        if (bytes.length > limit) throw new IOException("Wing release response exceeds size limit.");
        return bytes;
    }
    private static void schema(Map<String, Object> data) throws IOException {
        if (!(data.get("schema") instanceof Number) || ((Number) data.get("schema")).intValue() != 1) throw new IOException("Unsupported Wing release metadata schema.");
    }
    public static void version(String value) throws IOException {
        if (value == null || !VERSION.matcher(value).matches()) throw new IOException("Expected a fixed Wing release version.");
    }
    private static int compare(String left, String right) {
        String[] a = left.split("[.-]"), b = right.split("[.-]");
        for (int i = 0; i < 3; i++) { int result = new java.math.BigInteger(a[i]).compareTo(new java.math.BigInteger(b[i])); if (result != 0) return result; }
        if (a.length == b.length) return 0;
        return a.length == 3 ? 1 : -1;
    }
    @SuppressWarnings("unchecked")
    public static boolean compatible(Map<String, Object> release, String gradle, int java, List<String> android) {
        try {
            var c = (Map<String, Object>) release.get("compatibility");
            if (android.isEmpty()) return false;
            boolean tuples = c.containsKey("toolchains");
            if (!tuples && (!((List<?>) c.get("gradle")).contains(gradle) || !((List<?>) c.get("java")).contains(java))) return false;
            for (String toolchain : android) {
                String[] t = toolchain.split(":");
                if (t.length != 3 || (tuples ? !WingToolchain.verified(c, t[0], gradle, java) : !((List<?>) c.get("agp")).contains(t[0]))
                    || Integer.parseInt(t[1]) < ((Number) c.get("compileSdkMin")).intValue()
                    || Integer.parseInt(t[2]) < ((Number) c.get("minSdkMin")).intValue()) return false;
            }
            return true;
        } catch (RuntimeException e) { return false; }
    }
    @SuppressWarnings("unchecked")
    public Map<String, Object> recommended(String current, String gradle, int java, List<String> android, long timeout) throws Exception {
        version(current);
        var index = parseObject(fetch("wing/releases/stable.json", timeout, 262144)); schema(index);
        if (!(index.get("releases") instanceof List)) throw new IOException("Missing Wing release list.");
        Map<String, Object> best = null;
        Set<String> seen = new HashSet<>();
        for (Object item : (List<?>) index.get("releases")) {
            if (!(item instanceof Map)) throw new IOException("Invalid Wing release entry.");
            var release = (Map<String, Object>) item;
            String v = (String) release.get("version"); version(v);
            if (!seen.add(v)) throw new IOException("Duplicate Wing release entry.");
            if (v.contains("-") || !Boolean.TRUE.equals(release.get("recommended")) || !v.split("\\.")[0].equals(current.split("\\.")[0])) continue;
            if (compare(v, current) <= 0 || !compatible(release, gradle, java, android)) continue;
            if (best == null || compare(v, (String) best.get("version")) > 0) best = release;
        }
        return best;
    }
    @SuppressWarnings("unchecked")
    public Map<String, Object> verifyRelease(String target, String manifestSha, String gradle, int java, List<String> android) throws Exception {
        version(target);
        Path saved = cache.resolve(target + ".json");
        byte[] raw;
        try { raw = offline ? Files.readAllBytes(saved) : fetch("wing/releases/" + target + ".json", 15000, 1048576); }
        catch (Exception unavailable) {
            if (!Files.isRegularFile(saved)) throw unavailable;
            raw = Files.readAllBytes(saved);
        }
        if (manifestSha != null && (!manifestSha.matches("[a-f0-9]{64}") || !sha(raw).equals(manifestSha))) throw new IOException("Wing manifest checksum mismatch.");
        var manifest = parseObject(raw); schema(manifest);
        if (!target.equals(manifest.get("version")) || !compatible(manifest, gradle, java, android)) throw new IOException("Wing release is incompatible with this build.");
        if (!(manifest.get("artifacts") instanceof List)) throw new IOException("Missing Wing artifacts.");
        Set<String> required = new HashSet<>(), seen = new HashSet<>();
        for (String module : MODULES) for (String ext : List.of("aar", "pom", "module")) required.add("com/lumawing/" + module + "/" + target + "/" + module + "-" + target + "." + ext);
        for (String plugin : List.of("wing-gradle-plugin", "repositories")) for (String ext : List.of("jar", "pom", "module")) required.add("com/lumawing/" + plugin + "/" + target + "/" + plugin + "-" + target + "." + ext);
        for (String id : List.of("sdk", "repositories")) required.add("com/lumawing/" + id + "/com.lumawing." + id + ".gradle.plugin/" + target + "/com.lumawing." + id + ".gradle.plugin-" + target + ".pom");
        for (Object value : (List<?>) manifest.get("artifacts")) {
            var artifact = (Map<String, Object>) value;
            String path = (String) artifact.get("path"), digest = (String) artifact.get("sha256");
            if (path == null || !path.startsWith("com/lumawing/") || !path.contains("/" + target + "/") || path.contains("..") || !path.matches("[A-Za-z0-9_./-]+")
                || digest == null || !digest.matches("[a-f0-9]{64}") || !seen.add(path)) throw new IOException("Invalid Wing artifact entry.");
            Path local = cache.resolve("objects").resolve(digest);
            byte[] data = Files.isRegularFile(local) ? Files.readAllBytes(local) : null;
            if (data == null || !sha(data).equals(digest)) data = fetch(path, 30000, 134217728);
            if (!sha(data).equals(digest) || !(artifact.get("size") instanceof Number) || data.length != ((Number) artifact.get("size")).longValue()) throw new IOException("Wing artifact checksum mismatch: " + path);
            atomic(local, data);
        }
        if (!seen.containsAll(required)) throw new IOException("Incomplete Wing release: missing libraries, plugins or metadata.");
        atomic(saved, raw);
        return manifest;
    }
    public static String pin(Path properties) throws Exception {
        String text = Files.readString(properties); Matcher matcher = PIN.matcher(text);
        if (!matcher.find()) throw new IOException("Add wingSdkVersion once to the root gradle.properties.");
        String version = matcher.group(2).trim();
        if (matcher.find()) throw new IOException("Duplicate wingSdkVersion entries in root gradle.properties.");
        version(version);
        Properties parsed = new Properties(); try (var reader = Files.newBufferedReader(properties)) { parsed.load(reader); }
        if (!version.equals(parsed.getProperty("wingSdkVersion"))) throw new IOException("Use a plain wingSdkVersion=<version> entry without continuation or escapes.");
        return version;
    }
    public static void atomic(Path target, byte[] data) throws IOException {
        Files.createDirectories(target.toAbsolutePath().getParent());
        Path temp = Files.createTempFile(target.toAbsolutePath().getParent(), ".wing-", ".tmp");
        try {
            if (Files.exists(target) && Files.getFileStore(target).supportsFileAttributeView("posix")) Files.setPosixFilePermissions(temp, Files.getPosixFilePermissions(target));
            Files.write(temp, data);
            try (var channel = FileChannel.open(temp, StandardOpenOption.WRITE)) { channel.force(true); }
            Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally { Files.deleteIfExists(temp); }
    }
    /** Caller holds the project update lock; detect edits made while downloads were running. */
    public static void switchPin(Path properties, byte[] original, String from, String to, Path history) throws Exception {
        version(to);
        if (!Arrays.equals(original, Files.readAllBytes(properties)) || !pin(properties).equals(from)) throw new IOException("gradle.properties changed during verification; no version was changed.");
        String text = new String(original, java.nio.charset.StandardCharsets.UTF_8);
        Matcher matcher = PIN.matcher(text); matcher.find();
        String updated = text.substring(0, matcher.start(2)) + to + text.substring(matcher.end(2));
        byte[] previousHistory = Files.isRegularFile(history) ? Files.readAllBytes(history) : null;
        atomic(history, json(Map.of("schema", 1, "from", from, "to", to)));
        try { atomic(properties, updated.getBytes(java.nio.charset.StandardCharsets.UTF_8)); }
        catch (IOException failure) {
            try { if (previousHistory == null) Files.deleteIfExists(history); else atomic(history, previousHistory); }
            catch (IOException restoreFailure) { failure.addSuppressed(restoreFailure); }
            throw failure;
        }
    }
}
