package com.lumawing.gradle;

import groovy.json.JsonOutput;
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
        config.put("appsflyer_dev_key", "fake-af"); config.put("admob_app_id", "fake-admob");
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
        assertTrue(xml.contains("google_app_id")); assertTrue(xml.contains("fake-admob"));
        assertTrue(Files.isRegularFile(directory.resolve("build/generated/assets/wing/config.json")));
    }
    @Test public void mismatchedPackageFailsWithStableBuildCode() throws Exception {
        Path directory = prepare("com.wrong.demo");
        String output = GradleRunner.create().withProjectDir(directory.toFile()).withPluginClasspath().withArguments("generate", "--offline", "--console=plain").buildAndFail().getOutput();
        assertTrue(output.contains("WING-8002")); assertFalse(output.contains("fake-af"));
    }
}
