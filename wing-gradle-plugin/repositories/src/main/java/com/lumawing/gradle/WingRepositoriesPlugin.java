package com.lumawing.gradle;

import org.gradle.api.Plugin;
import org.gradle.api.initialization.Settings;
import org.gradle.api.artifacts.dsl.RepositoryHandler;
import org.gradle.api.artifacts.repositories.MavenArtifactRepository;
import org.gradle.api.credentials.PasswordCredentials;
import org.gradle.api.GradleException;
import java.net.URI;
import java.util.Properties;

/** Settings and Android plugins use separate artifacts so AGP does not leak into Settings. */
public final class WingRepositoriesPlugin implements Plugin<Settings> {
    @Override public void apply(Settings settings) {
        Properties release = new Properties();
        try (var input = getClass().getResourceAsStream("/wing-repositories-release.properties")) {
            release.load(input);
        } catch (Exception e) { throw new GradleException("WING-8006: Cannot read Wing plugin version.", e); }
        String version = release.getProperty("sdkVersion");
        String requested = settings.getProviders().gradleProperty("wingSdkVersion").getOrNull();
        if (requested != null && !requested.equals(version))
            throw new GradleException("WING-8006: wingSdkVersion=" + requested + ", repositories plugin=" + version + ". Use one Wing version.");
        var bootstrap = settings.getPluginManagement().getRepositories().findByName("wingDownloads");
        String override = settings.getProviders().gradleProperty("wingMavenRepository").getOrNull();
        URI address = override != null ? settings.getSettingsDir().toPath().resolve(override).toUri() :
            bootstrap instanceof MavenArtifactRepository ? ((MavenArtifactRepository) bootstrap).getUrl() :
            URI.create("https://wing-maven.cn-sh2.ufileos.com/");
        if (override != null && override.matches("^[a-zA-Z][a-zA-Z0-9+.-]*:.*")) address = URI.create(override);
        if (!("https".equals(address.getScheme()) || "file".equals(address.getScheme())) || address.getUserInfo() != null || address.getQuery() != null || address.getFragment() != null)
            throw new GradleException("WING-8006: Wing repository must use HTTPS (or file for local staging), without embedded credentials.");
        final URI repository = address;
        settings.getPluginManagement().getPlugins().id("com.lumawing.sdk").version(version);
        RepositoryHandler repositories = settings.getDependencyResolutionManagement().getRepositories();
        if (repositories.withType(MavenArtifactRepository.class).stream().noneMatch(r -> r.getUrl().equals(repository)))
            repositories.maven(repo -> {
                repo.setName("wingDownloads"); repo.setUrl(repository);
                repo.content(content -> content.includeGroupByRegex("com\\.lumawing(\\..*)?"));
                if ("true".equals(settings.getProviders().gradleProperty("wingMavenAuthenticated").getOrNull())) repo.credentials(PasswordCredentials.class);
            });
        if (repositories.findByName("Google") == null) repositories.google();
        if (repositories.findByName("MavenRepo") == null) repositories.mavenCentral();
        for (String url : new String[] {
            "https://jfrog.anythinktech.com/artifactory/overseas_sdk",
            "https://artifact.taurusx.com/artifactory/taurusx-sdk",
            "https://artifact.bytedance.com/repository/pangle",
            "https://dl-maven-android.mintegral.com/repository/mbridge_android_sdk_oversea"
        }) if (repositories.withType(MavenArtifactRepository.class).stream().noneMatch(r -> r.getUrl().toString().replaceAll("/$", "").equals(url)))
            repositories.maven(repo -> repo.setUrl(url));
        settings.getGradle().rootProject(root -> {
            root.getExtensions().getExtraProperties().set("wingRepositoriesVersion", version);
            root.getExtensions().getExtraProperties().set("wingResolvedRepository", repository.toString());
        });
    }
}
