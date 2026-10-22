plugins { `java-gradle-plugin`; `maven-publish` }
group = "com.lumawing"
version = rootProject.version
java { toolchain { languageVersion.set(JavaLanguageVersion.of(17)) } }
gradlePlugin { plugins { create("repositories") { id = "com.lumawing.repositories"; implementationClass = "com.lumawing.gradle.WingRepositoriesPlugin" } } }
publishing { repositories { maven { name = "wingLocal"; url = uri(rootDir.resolve("../build/maven-repository")) } } }
apply(from = rootDir.resolve("../gradle/wing-publish.gradle"))
