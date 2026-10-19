package com.lumawing.gradle;

import org.gradle.api.Plugin;
import org.gradle.api.initialization.Settings;
import org.gradle.api.artifacts.dsl.RepositoryHandler;

/** Settings and Android plugins use separate artifacts so AGP does not leak into Settings. */
public final class WingRepositoriesPlugin implements Plugin<Settings> {
    @Override public void apply(Settings settings) {
        RepositoryHandler repositories = settings.getDependencyResolutionManagement().getRepositories();
        repositories.google(); repositories.mavenCentral();
        for (String url : new String[] {
            "https://jfrog.anythinktech.com/artifactory/overseas_sdk",
            "https://artifact.taurusx.com/artifactory/taurusx-sdk",
            "https://artifact.bytedance.com/repository/pangle",
            "https://dl-maven-android.mintegral.com/repository/mbridge_android_sdk_oversea"
        }) repositories.maven(repo -> repo.setUrl(url));
    }
}
