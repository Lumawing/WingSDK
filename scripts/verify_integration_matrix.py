#!/usr/bin/env python3
"""Independent CP builds against staged Maven artifacts, including custom manifest overlays."""
import json
import os
import subprocess
import tempfile
from pathlib import Path
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]


def run_matrix(repository, snapshot, offline=False, *, agp='8.10.1', compile_sdk=36,
               java_home=None, gradle_executable=None, cases=None, init_script=None,
               label='', minified=False, java_target=17):
    version = (ROOT/'wing-version.properties').read_text().strip().split('=', 1)[1]
    results = []
    with tempfile.TemporaryDirectory(prefix='wing-cp-matrix-') as temporary:
        for language, dsl, legacy in (cases or [('java', 'groovy', True), ('kotlin', 'kts', False), ('kotlin', 'groovy', False)]):
            name = f'{label}{language}-{dsl}'
            home = Path(temporary)/name
            (home/'app/src/custom').mkdir(parents=True)
            (home/'app/src/beta').mkdir()
            (home/'app/src/main/java/example').mkdir(parents=True)
            (home/'gradle.properties').write_text(f'android.useAndroidX=true\nwingSdkVersion={version}\norg.gradle.jvmargs=-Xmx4g\nwingAutoCheckUpdates=false\n')
            local_sdk = ROOT/'local.properties'
            if local_sdk.exists(): (home/'local.properties').write_bytes(local_sdk.read_bytes())
            repository_url = Path(repository).resolve().as_uri()
            if dsl == 'kts':
                settings = f'''pluginManagement {{
    plugins {{ id("com.lumawing.repositories") version providers.gradleProperty("wingSdkVersion").get() }}
    repositories {{ maven {{ name = "wingDownloads"; url = uri("{repository_url}") }}; google(); mavenCentral(); gradlePluginPortal() }}
}}
plugins {{ id("com.lumawing.repositories") }}
dependencyResolutionManagement {{ repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS) }}
rootProject.name="matrix"
include(":app")
'''
                app = '''plugins { id("com.android.application") version "8.10.1"; id("org.jetbrains.kotlin.android") version "2.2.21"; id("com.lumawing.sdk") }
android {
 namespace="example"; compileSdk=36
 defaultConfig { applicationId="com.xyzytest.testtesttest"; minSdk=24; targetSdk=36 }
 sourceSets.getByName("main").manifest.srcFile("src/custom/Main.xml")
 flavorDimensions += "channel"
 productFlavors { create("alpha") { dimension="channel" }; create("beta") { dimension="channel" } }
 compileOptions { sourceCompatibility=JavaVersion.VERSION_17; targetCompatibility=JavaVersion.VERSION_17 }
 buildTypes { getByName("release") { isMinifyEnabled=true; proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt")) } }
}
wingSdk { productCode.set("G1017") }
'''
                (home/'settings.gradle.kts').write_text(settings)
                app_file = home/'app/build.gradle.kts'
            else:
                old = "id 'com.lumawing.sdk' version providers.gradleProperty('wingSdkVersion').get()" if legacy else ''
                repeated = f"repositories {{ maven {{ url=uri('{repository_url}') }} }}" if legacy else ''
                settings = f'''pluginManagement {{
 plugins {{ id 'com.lumawing.repositories' version providers.gradleProperty('wingSdkVersion').get(); {old} }}
 repositories {{ maven {{ name='wingDownloads'; url=uri('{repository_url}') }}; google(); mavenCentral(); gradlePluginPortal() }}
}}
plugins {{ id 'com.lumawing.repositories' }}
dependencyResolutionManagement {{ repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS); {repeated} }}
rootProject.name='matrix'
include ':app'
'''
                kotlin = "; id 'org.jetbrains.kotlin.android' version '2.2.21'" if language == 'kotlin' else ''
                app = '''plugins { id 'com.android.application' version '8.10.1'; id 'com.lumawing.sdk' KOTLIN }
android {
 namespace 'example'; compileSdk 36
 defaultConfig { applicationId 'com.xyzytest.testtesttest'; minSdk 24; targetSdk 36 }
 sourceSets.main.manifest.srcFile 'src/custom/Main.xml'
 flavorDimensions 'channel'
 productFlavors { alpha { dimension 'channel' }; beta { dimension 'channel' } }
 compileOptions { sourceCompatibility JavaVersion.VERSION_17; targetCompatibility JavaVersion.VERSION_17 }
 buildTypes { release { minifyEnabled true; proguardFiles getDefaultProguardFile('proguard-android-optimize.txt') } }
}
wingSdk { productCode.set('G1017') }
'''.replace('KOTLIN', kotlin)
                (home/'settings.gradle').write_text(settings)
                app_file = home/'app/build.gradle'
            app = app.replace('8.10.1', agp).replace('compileSdk=36', f'compileSdk={compile_sdk}').replace('compileSdk 36', f'compileSdk {compile_sdk}')
            if java_target == 8:
                app = app.replace('JavaVersion.VERSION_17', 'JavaVersion.VERSION_1_8')
            # The SDK must not raise the host targetSdk or force its own Java source level.
            app = app.replace('targetSdk=36', 'targetSdk=34').replace('targetSdk 36', 'targetSdk 34')
            app_file.write_text(app)
            (home/'app/src/custom/Main.xml').write_text('<manifest xmlns:android="http://schemas.android.com/apk/res/android"><application android:allowBackup="false" /></manifest>')
            (home/'app/src/beta/AndroidManifest.xml').write_text('<manifest xmlns:android="http://schemas.android.com/apk/res/android"><application android:allowBackup="true" /></manifest>')
            if language == 'java':
                (home/'app/src/main/java/example/Integration.java').write_text('package example; import com.lumawing.sdk.WingSDK; public class Integration { public void start(android.app.Application app) { WingSDK.initialize(app); WingSDK.rewarded(); } }')
            else:
                (home/'app/src/main/java/example/Integration.kt').write_text('package example\nimport com.lumawing.sdk.WingSDK\nclass Integration { fun start(app: android.app.Application) { WingSDK.initialize(app); WingSDK.rewarded() } }')
            init = home/'fixture.init.gradle'
            init.write_text("allprojects { pluginManager.withPlugin('com.lumawing.sdk') { extensions.getByName('wingSdk').snapshotFile.set(file("+json.dumps(str(Path(snapshot).resolve()))+")) } }")
            with init.open('a') as stream:
                stream.write("\nallprojects { pluginManager.withPlugin('com.lumawing.sdk') { tasks.register('verifyWingHost') { doLast { "
                    "assert rootProject.tasks.getByName('wingCheckUpdates').toolchains.get() == [" + json.dumps(f'{agp}:{compile_sdk}:24') + "]; "
                    "assert android.defaultConfig.targetSdk == 34; "
                    "} } } }\n")
            tasks = [':app:assembleAlphaDebug', ':app:assembleBetaDebug', ':app:verifyWingHost']
            if minified or (language == 'kotlin' and dsl == 'groovy'): tasks.append(':app:assembleAlphaRelease')
            logs = ROOT/'build/reports/delivery'; logs.mkdir(parents=True, exist_ok=True)
            logfile = logs/f'matrix-{name}.log'
            print(f'matrix {name}: running', flush=True)
            with logfile.open('w') as out:
                command = [str(gradle_executable or ROOT/'gradlew'), '-p', str(home), *tasks, '--init-script', str(init), '--console=plain', '--max-workers=2']
                if init_script: command += ['--init-script', str(Path(init_script).resolve())]
                if offline: command.append('--offline')
                env = dict(os.environ)
                if java_home: env['JAVA_HOME'] = str(java_home)
                try:
                    code = subprocess.run(command, cwd=ROOT, env=env, stdout=out, stderr=subprocess.STDOUT,
                                          timeout=600).returncode
                except subprocess.TimeoutExpired as error:
                    raise RuntimeError(f'Matrix {name} exceeded 10 minutes; inspect {logfile}') from error
            if code: raise RuntimeError(f'Matrix {name} failed; inspect {logfile}')
            for variant, expected in [('alphaDebug', 'false'), ('betaDebug', 'true')]:
                paths = list((home/f'app/build/intermediates/merged_manifests/{variant}').rglob('AndroidManifest.xml'))
                if len(paths) != 1: raise RuntimeError(f'Missing merged manifest: {name}/{variant}')
                manifest = ET.parse(paths[0]).getroot()
                value = manifest.find('application').get('{http://schemas.android.com/apk/res/android}allowBackup')
                if value != expected: raise RuntimeError(f'Host manifest preference changed: {name}/{variant}={value}')
                if manifest.find('uses-sdk').get('{http://schemas.android.com/apk/res/android}targetSdkVersion') != '34':
                    raise RuntimeError(f'Host targetSdk changed: {name}/{variant}')
            if 'Missing class ' in logfile.read_text(): raise RuntimeError(f'Matrix {name} has missing classes')
            if java_target == 8 and language == 'java':
                classes = list((home/'app/build/intermediates/javac/alphaDebug').rglob('Integration.class'))
                if len(classes) != 1 or int.from_bytes(classes[0].read_bytes()[6:8], 'big') != 52:
                    raise RuntimeError('Wing changed the host Java 8 compilation target.')
            results.append(dict(language=language, dsl=dsl, agp=agp, compile_sdk=compile_sdk, java_target=java_target,
                                legacy_configuration=legacy, variants=tasks, host_manifest_preserved=True, host_target_sdk_preserved=True))
            print(f'matrix {name}: passed', flush=True)
    return results


if __name__ == '__main__':
    import argparse
    p=argparse.ArgumentParser(); p.add_argument('--repository', required=True); p.add_argument('--snapshot', required=True); p.add_argument('--offline', action='store_true')
    args=p.parse_args(); print(json.dumps(run_matrix(args.repository,args.snapshot,args.offline),indent=2))
