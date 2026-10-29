package com.lumawing.gradle;

import org.junit.*;
import org.junit.rules.TemporaryFolder;
import org.gradle.testkit.runner.GradleRunner;
import java.nio.file.*;
import java.util.*;
import static org.junit.Assert.*;

public class WingMaintenanceTaskTest {
    @Rule public TemporaryFolder temp = new TemporaryFolder();
    Path root, repo;
    String current;
    @Before public void setup() throws Exception {
        root=temp.newFolder("consumer").toPath(); repo=temp.newFolder("maven").toPath();
        Properties release=new Properties(); try (var in=getClass().getResourceAsStream("/wing-release.properties")) {release.load(in);} current=release.getProperty("sdkVersion");
        Files.writeString(root.resolve("settings.gradle"),"rootProject.name='maintenance-test'\n");
        Files.writeString(root.resolve("gradle.properties"),"wingSdkVersion="+current+"\n");
        Files.writeString(root.resolve("build.gradle"),"plugins { id 'com.lumawing.sdk' }\ntasks.withType(com.lumawing.gradle.WingMaintenanceTask).configureEach { repository.set('"+repo.toUri()+"'); toolchains.set(['8.10.1:36:24']) }\ntasks.register('unrelated')\n");
        WingReleaseClientTest.release(repo,current);
        String next="1.9.0";
        String hash=WingReleaseClientTest.release(repo,next);
        WingReleaseClientTest.put(repo,"wing/releases/stable.json",WingReleaseClient.json(Map.of("schema",1,"releases",List.of(Map.of("version",next,"recommended",true,"compatibility",WingReleaseClientTest.compatibility(),"manifestSha256",hash)))));
    }
    GradleRunner runner(String... args) { List<String> all=new ArrayList<>(List.of(args));all.add("--console=plain");return GradleRunner.create().withProjectDir(root.toFile()).withPluginClasspath().withArguments(all); }
    @Test public void checkIsReadOnlyAndReusesConfigurationCache() throws Exception {
        runner("wingCheckUpdates","--configuration-cache").build();
        assertTrue(runner("wingCheckUpdates","--configuration-cache").build().getOutput().contains("Reusing configuration cache"));
        assertEquals(current,WingReleaseClient.pin(root.resolve("gradle.properties")));
    }
    @Test public void successfulUpdateChangesOnlyVersionAndRecordsRollback() throws Exception {
        assertTrue(runner("wingUpdate").build().getOutput().contains("1.9.0"));
        assertEquals("1.9.0",WingReleaseClient.pin(root.resolve("gradle.properties")));
        assertEquals(current,WingReleaseClient.parseObject(Files.readAllBytes(root.resolve(".wing/updates/previous.json"))).get("from"));
    }
    @Test public void mixedInvocationAndOverridesFailWithoutMutation() throws Exception {
        assertTrue(runner("wingUpdate","unrelated").buildAndFail().getOutput().contains("alone"));
        assertTrue(runner("wingUpdate","-PwingSdkVersion="+current).buildAndFail().getOutput().contains("overrides"));
        assertEquals(current,WingReleaseClient.pin(root.resolve("gradle.properties")));
    }
    @Test public void missingDownloadDoesNotChangePin() throws Exception {
        Files.delete(repo.resolve("com/lumawing/wingsdk/1.9.0/wingsdk-1.9.0.aar"));
        runner("wingUpdate").buildAndFail();
        assertEquals(current,WingReleaseClient.pin(root.resolve("gradle.properties")));
    }
    @Test public void automaticCheckIsThrottledAndOfflineDoesNotTouchState() throws Exception {
        runner("wingAutoCheckUpdates","--offline").build();
        assertFalse(Files.exists(root.resolve(".wing/updates/last-attempt.txt")));
        runner("wingAutoCheckUpdates").build();
        Path check=root.resolve(".wing/updates/last-attempt.txt");String first=Files.readString(check);
        Files.delete(repo.resolve("wing/releases/stable.json"));
        runner("wingAutoCheckUpdates").build(); assertEquals(first,Files.readString(check));
    }
    @Test public void rollbackUsesVerifiedCacheWithoutNetwork() throws Exception {
        WingReleaseClientTest.release(repo,"1.0.1");
        new WingReleaseClient(repo.toUri().toString(),root.resolve(".wing"),false).verifyRelease("1.0.1",null,"8.11.1",17,WingReleaseClientTest.ANDROID);
        WingReleaseClientTest.put(root,".wing/updates/previous.json",WingReleaseClient.json(Map.of("schema",1,"from","1.0.1","to",current)));
        runner("wingRollback","--offline").build();
        assertEquals("1.0.1",WingReleaseClient.pin(root.resolve("gradle.properties")));
    }
    @Test public void duplicatePinAndStaleRollbackAreRejected() throws Exception {
        Files.writeString(root.resolve("gradle.properties"),"wingSdkVersion="+current+"\nwingSdkVersion="+current+"\n");
        assertTrue(runner("wingUpdate").buildAndFail().getOutput().contains("Duplicate"));
        Files.writeString(root.resolve("gradle.properties"),"wingSdkVersion="+current+"\n");
        WingReleaseClientTest.put(root,".wing/updates/previous.json",WingReleaseClient.json(Map.of("schema",1,"from","1.0.1","to","1.0.0")));
        assertTrue(runner("wingRollback").buildAndFail().getOutput().contains("changed after"));
        assertEquals(current,WingReleaseClient.pin(root.resolve("gradle.properties")));
    }
    @Test public void unavailableCheckDoesNotFailAutomaticBuildOrMutatePin() throws Exception {
        Files.delete(repo.resolve("wing/releases/stable.json"));
        runner("wingAutoCheckUpdates").build();
        assertEquals(current,WingReleaseClient.pin(root.resolve("gradle.properties")));
        assertTrue(runner("wingCheckUpdates").buildAndFail().getOutput().contains("WING-8007"));
    }
}
