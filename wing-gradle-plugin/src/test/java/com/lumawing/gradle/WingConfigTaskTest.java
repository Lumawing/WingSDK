package com.lumawing.gradle;

import groovy.json.JsonOutput;
import groovy.json.JsonSlurper;
import org.gradle.testkit.runner.GradleRunner;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import static org.junit.Assert.*;

public class WingConfigTaskTest {
    @Rule public TemporaryFolder temporary = new TemporaryFolder();
    private Path prepare(String packageName) throws Exception {
        Path directory = temporary.getRoot().toPath();
        Files.writeString(directory.resolve("settings.gradle"), "rootProject.name='wing-config-test'\n");
        Map<String, Object> firebase = Map.of("project_info", Map.of("project_id", "fixture-project"),
            "client", List.of(Map.of("client_info", Map.of("mobilesdk_app_id", "1:123:android:test", "android_client_info", Map.of("package_name", "com.test.demo")),
                "api_key", List.of(Map.of("current_key", "fake-key")))));
        Map<String, Object> config = new LinkedHashMap<>();
        config.put("product_id", "G1"); config.put("package", "com.test.demo"); config.put("platform", "android");
        config.put("firebase", Map.of("content", JsonOutput.toJson(firebase)));
        config.put("appsflyer_dev_key", "fake-af"); config.put("admob_app_id", "ca-app-pub-3940256099942544~3347511713");
        config.put("topon", Map.of("app_id", "fake-app", "app_key", "fake-key", "placements", List.of()));
        config.put("required_events", List.of("ad_impression", "ad_impression_001"));
        config.put("af_revenue_deduction_percent", 20); config.put("af_ecpm_threshold", 5);
        Files.writeString(directory.resolve("fixture.json"), JsonOutput.toJson(Map.of("fetched_at", System.currentTimeMillis(), "config", config)));
        Files.writeString(directory.resolve("build.gradle"), """
            plugins { id 'com.lumawing.sdk' }
            tasks.register('generate', com.lumawing.gradle.WingConfigTask) {
                productCode.set('G1')
                applicationId.set('%s')
                offline.set(true)
                pinnedSnapshot.set(layout.projectDirectory.file('fixture.json'))
                snapshotCache.set(layout.projectDirectory.file('.wing/snapshot.json'))
                resDirectory.set(layout.buildDirectory.dir('generated/res'))
                assetsDirectory.set(layout.buildDirectory.dir('generated/assets'))
                manifestFile.set(layout.buildDirectory.file('generated/AndroidManifest.xml'))
            }
            """.formatted(packageName));
        return directory;
    }
    @Test public void pinnedSnapshotGeneratesResourcesAndAssetsWithoutNetwork() throws Exception {
        Path directory = prepare("com.test.demo");
        GradleRunner.create().withProjectDir(directory.toFile()).withPluginClasspath().withArguments("generate", "--offline", "--console=plain").build();
        String xml = Files.readString(directory.resolve("build/generated/res/values/wing.xml"));
        assertTrue(xml.contains("google_app_id")); assertTrue(xml.contains("ca-app-pub-3940256099942544~3347511713"));
        assertTrue(Files.isRegularFile(directory.resolve("build/generated/assets/wing/config.json")));
    }
    @Test public void adUnitInPlaceOfAppIdFailsBeforePackaging() throws Exception {
        Path directory = prepare("com.test.demo");
        Path fixture = directory.resolve("fixture.json");
        Files.writeString(fixture, Files.readString(fixture).replace("~3347511713", "/6300978111"));
        String output = run(directory, true);
        assertTrue(output.contains("WING-8005") && output.contains("admob_app_id"));
    }
    @Test public void mismatchedPackageFailsWithStableBuildCode() throws Exception {
        Path directory = prepare("com.wrong.demo");
        String output = GradleRunner.create().withProjectDir(directory.toFile()).withPluginClasspath().withArguments("generate", "--offline", "--console=plain").buildAndFail().getOutput();
        assertTrue(output.contains("WING-8002")); assertFalse(output.contains("fake-af"));
    }
    @Test @SuppressWarnings("unchecked")
    public void optionalChannelRulesArePreservedWithoutRewritingDefaultsOrEnablingPush() throws Exception {
        Path directory = prepare("com.test.demo");
        Path fixture = directory.resolve("fixture.json");
        Map<String, Object> envelope = (Map<String, Object>) new JsonSlurper().parseText(Files.readString(fixture));
        Map<String, Object> config = (Map<String, Object>) envelope.get("config");
        Map<String, Object> rules = Map.of(
            "Facebook Ads", Map.of("af_revenue_deduction_percent", 0, "af_ecpm_threshold", 0),
            "future-channel", Map.of("af_revenue_deduction_percent", 50, "af_ecpm_threshold", 5.5),
            "invalid-entry", Map.of("af_ecpm_threshold", 0));
        config.put("af_media_source_rules", rules);
        Files.writeString(fixture, JsonOutput.toJson(envelope));
        run(directory, false);
        // Optional rules are validated by the runtime parser with per-entry fallback;
        // the build plugin must preserve the server response, including unknown keys.
        String packaged = Files.readString(directory.resolve("build/generated/assets/wing/config.json"));
        assertEquals(Files.readString(fixture), packaged);
        assertFalse(Files.readString(directory.resolve("build/generated/AndroidManifest.xml")).contains("WingFirebaseBootstrapProvider"));
    }
    @SuppressWarnings("unchecked")
    private void push(Path directory, Object enabled, boolean messaging, boolean sender) throws Exception {
        Path fixture = directory.resolve("fixture.json");
        Map<String, Object> envelope = (Map<String, Object>) new JsonSlurper().parseText(Files.readString(fixture));
        Map<String, Object> config = (Map<String, Object>) envelope.get("config");
        Map<String, Object> section = (Map<String, Object>) config.get("firebase");
        if (enabled == null) section.remove("push_enabled");
        else section.put("push_enabled", enabled);
        Map<String, Object> firebase = (Map<String, Object>) new JsonSlurper().parseText((String) section.get("content"));
        if (sender) ((Map<String, Object>) firebase.get("project_info")).put("project_number", "123");
        section.put("content", JsonOutput.toJson(firebase));
        Files.writeString(fixture, JsonOutput.toJson(envelope));
        Files.writeString(directory.resolve("build.gradle"), "\ntasks.named('generate') { messagingCoordinates.set(" +
            (messaging ? "['com.google.firebase:firebase-messaging:25.1.3']" : "[]") + ") }\n", java.nio.file.StandardOpenOption.APPEND);
    }
    private String run(Path directory, boolean fails) {
        GradleRunner runner = GradleRunner.create().withProjectDir(directory.toFile()).withPluginClasspath()
            .withArguments("generate", "--offline", "--console=plain");
        return (fails ? runner.buildAndFail() : runner.build()).getOutput();
    }
    @Test public void pushGeneratesOnlyBootstrapAndRemovalCleansStaleOutput() throws Exception {
        Path directory = prepare("com.test.demo"); push(directory, true, true, true); run(directory, false);
        Path bootstrap = directory.resolve("build/generated/assets/wing/firebase-bootstrap.json");
        String manifest = Files.readString(directory.resolve("build/generated/AndroidManifest.xml"));
        assertTrue(manifest.contains("WingFirebaseBootstrapProvider"));
        assertTrue(manifest.contains("com.test.demo.wing.firebase.bootstrap"));
        assertTrue(manifest.contains("android:exported=\"false\""));
        assertFalse(manifest.contains("MESSAGING_EVENT"));
        assertTrue(Files.readString(bootstrap).contains("sender_id"));
        push(directory, false, false, true); run(directory, false);
        assertFalse(Files.exists(bootstrap));
        assertFalse(Files.readString(directory.resolve("build/generated/AndroidManifest.xml")).contains("WingFirebaseBootstrapProvider"));
    }
    @Test public void enabledPushRequiresHostMessaging() throws Exception {
        Path directory = prepare("com.test.demo"); push(directory, true, false, true);
        String output = run(directory, true); assertTrue(output.contains("WING-8003")); assertTrue(output.contains("Add implementation"));
    }
    @Test public void hostMessagingUsesTheSameBootstrapWithoutEnablingInternalPush() throws Exception {
        Path directory = prepare("com.test.demo");
        Path generated = directory.resolve("build/generated");
        Path bootstrap = generated.resolve("assets/wing/firebase-bootstrap.json");
        Path keep = generated.resolve("res/raw/wing_firebase_keep.xml");
        Path manifest = generated.resolve("AndroidManifest.xml");
        push(directory, true, true, true); run(directory, false);
        String internalBootstrap = Files.readString(bootstrap);
        String internalManifest = Files.readString(manifest);
        assertTrue(Files.readString(keep).contains("gcm_defaultSenderId"));
        for (Object flag : new Object[] {false, null}) {
            push(directory, flag, true, true); run(directory, false);
            assertEquals(internalBootstrap, Files.readString(bootstrap));
            assertEquals(internalManifest, Files.readString(manifest));
            assertTrue(Files.readString(keep).contains("gcm_defaultSenderId"));
            String snapshot = Files.readString(directory.resolve("fixture.json"));
            assertEquals(snapshot, Files.readString(generated.resolve("assets/wing/config.json")));
            assertEquals(snapshot, Files.readString(directory.resolve(".wing/snapshot.json")));
        }
        push(directory, null, false, true); run(directory, false);
        assertFalse(Files.exists(bootstrap));
        assertFalse(Files.exists(keep));
        assertFalse(Files.readString(manifest).contains("WingFirebaseBootstrapProvider"));
    }
    @Test public void hostMessagingRejectsConflictingVersions() throws Exception {
        Path directory = prepare("com.test.demo"); push(directory, false, true, true);
        Path gradle = directory.resolve("build.gradle");
        Files.writeString(gradle, Files.readString(gradle).replace("firebase-messaging:25.1.3", "firebase-messaging:24.0.0"));
        String output = run(directory, true);
        assertTrue(output.contains("WING-8003")); assertTrue(output.contains("firebase-messaging:25.1.3"));
    }
    @Test public void malformedSwitchIsNotSilentlyEnabled() throws Exception {
        Path directory = prepare("com.test.demo"); push(directory, "true", true, true);
        assertTrue(run(directory, true).contains("push_enabled must be a boolean"));
    }
    @Test public void allMessagingRequiresSenderIdentity() throws Exception {
        Path directory = prepare("com.test.demo");
        for (Object flag : new Object[] {true, false, null}) {
            push(directory, flag, true, false);
            String output = run(directory, true);
            assertTrue(output.contains("WING-8005")); assertTrue(output.contains("Sender ID"));
        }
    }
    @Test public void backgroundServiceCannotSilentlyRunOutsideFirebaseProcess() throws Exception {
        Path directory = prepare("com.test.demo");
        Files.writeString(directory.resolve("AndroidManifest.xml"), """
            <manifest xmlns:android="http://schemas.android.com/apk/res/android"><application>
              <service android:name="com.test.Push" android:process=":push">
                <intent-filter><action android:name="com.google.firebase.MESSAGING_EVENT" /></intent-filter>
              </service>
            </application></manifest>
            """);
        Files.writeString(directory.resolve("build.gradle"), "\ntasks.named('generate') { hostManifests.from(file('AndroidManifest.xml')) }\n", java.nio.file.StandardOpenOption.APPEND);
        for (boolean flag : new boolean[] {true, false}) {
            push(directory, flag, true, true);
            assertTrue(run(directory, true).contains("application's default process"));
        }
    }
}
