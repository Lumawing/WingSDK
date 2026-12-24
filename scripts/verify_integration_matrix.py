#!/usr/bin/env python3
"""Independent CP builds against staged Maven artifacts, including custom manifest overlays."""
import json
import hashlib
import os
import subprocess
import tempfile
import zipfile
from pathlib import Path
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]


def manifest_contract_digest(manifest):
    """Compare declarations, ignoring XML order and equivalent split <queries> blocks."""
    def node(element):
        children = [node(child) for child in element]
        if element.tag == 'manifest':
            query_children = [entry for child in children if child[0] == 'queries' for entry in child[3]]
            children = [child for child in children if child[0] != 'queries']
            if query_children:
                children.append(('queries', [], '', sorted(query_children, key=repr)))
        return (element.tag, sorted(element.attrib.items()), (element.text or '').strip(), sorted(children, key=repr))
    return hashlib.sha256(json.dumps(node(manifest), sort_keys=True).encode()).hexdigest()


def verify_fcm_parity(internal, external):
    """The internal sending switch must not change the host's FCM integration."""
    if not (internal['push_fixture'] and external['push_fixture']
            and internal['internal_push'] is True and external['internal_push'] is False):
        raise RuntimeError('Expected one internal and one host-only FCM fixture')
    for key in ('third_party_coordinates', 'manifest_contract_sha256'):
        if internal[key] != external[key]:
            raise RuntimeError(f'Internal and host-only FCM fixtures differ in {key}')


def run_matrix(repository, snapshot, offline=False, *, agp='8.10.1', compile_sdk=36,
               java_home=None, gradle_executable=None, cases=None, init_script=None,
               label='', minified=False, java_target=17, push=False, version=None, push_switch=None, debug_only=False,
               revenue=False):
    version = version or (ROOT/'wing-version.properties').read_text().strip().split('=', 1)[1]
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
            if push:
                # An external FCM host only needs to declare Messaging, without its own version.
                af = '; implementation("com.appsflyer:af-android-sdk")' if push_switch is not False else ''
                app += '\ndependencies { implementation("com.google.firebase:firebase-messaging")' + af + ' }\n'
                # Also exercise resource shrinking: bootstrap identity resources must survive.
                app += '\nandroid.buildTypes.getByName("release").isShrinkResources = true\n' if dsl == 'kts' else '\nandroid.buildTypes.release.shrinkResources = true\n'
            app_file.write_text(app)
            host_components = ''
            if push:
                host_components = '<service android:name="example.HostMessagingService" android:exported="false"><intent-filter><action android:name="com.google.firebase.MESSAGING_EVENT" /></intent-filter></service>'
                (home/'app/src/main/java/example/HostMessagingService.java').write_text('package example; public class HostMessagingService extends com.google.firebase.messaging.FirebaseMessagingService {}')
            (home/'app/src/custom/Main.xml').write_text('<manifest xmlns:android="http://schemas.android.com/apk/res/android"><application android:allowBackup="false">'+host_components+'</application></manifest>')
            (home/'app/src/beta/AndroidManifest.xml').write_text('<manifest xmlns:android="http://schemas.android.com/apk/res/android"><application android:allowBackup="true" /></manifest>')
            if language == 'java':
                source_file = home/'app/src/main/java/example/Integration.java'
                source_file.write_text('''package example;
import com.lumawing.sdk.WingSDK; import com.lumawing.sdk.api.*; import java.util.Map;
public class Integration { public void start(android.app.Application app) {
    WingSubscription subscription = WingSDK.addConversionDataListener(new WingConversionDataListener() {
        @Override public void onSuccess(Map<String, Object> data) {}
        @Override public void onError(WingError error) {}
    });
    WingSDK.initialize(app); WingSDK.rewarded(); subscription.close();
} }''')
                if not push:
                    source_file.write_text('''package example;
import com.lumawing.sdk.WingSDK;
public class Integration { public void start(android.app.Application app) {
    WingSDK.initialize(app); WingSDK.rewarded(); WingSDK.interstitial(); WingSDK.appOpen();
} }''')
            else:
                source_file = home/'app/src/main/java/example/Integration.kt'
                source_file.write_text('''package example
import com.lumawing.sdk.WingSDK
import com.lumawing.sdk.api.*
class Integration { fun start(app: android.app.Application) {
    val subscription = WingSDK.addConversionDataListener(object : WingConversionDataListener {
        override fun onSuccess(data: Map<String, Any?>) {}
    })
    WingSDK.initialize(app); WingSDK.rewarded(); subscription.close()
} }''')
                if not push:
                    source_file.write_text('''package example
import com.lumawing.sdk.WingSDK
class Integration { fun start(app: android.app.Application) {
    WingSDK.initialize(app); WingSDK.rewarded(); WingSDK.interstitial(); WingSDK.appOpen()
} }''')
            if revenue:
                # Keep this client reachable in minified builds; compiling then stripping it
                # would not validate the optional interface/getters under R8.
                if language == 'java':
                    (home/'app/src/main/java/example/RevenueClient.java').write_text('''package example;
import com.lumawing.sdk.WingSDK;
import com.lumawing.sdk.api.*;
public class RevenueClient {
    public static void show(android.app.Activity activity, final boolean aboutUnlock) {
        WingSDK.interstitial().show(activity, new WingAdRevenueListener() {
            @Override public void onRevenuePaid(WingAdRevenue info) {
                consume(info.getAmount(), info.getCurrency(), info.getImpressionId(),
                        info.getAmountUsd(), info.getPrecision(), info.getCreativeType(), aboutUnlock);
            }
            @Override public void onError(WingError error) {}
        });
    }
    private static void consume(Object... values) { android.util.Log.d("Client", java.util.Arrays.toString(values)); }
}
''')
                else:
                    (home/'app/src/main/java/example/RevenueClient.kt').write_text('''package example
import com.lumawing.sdk.WingSDK
import com.lumawing.sdk.api.*
class RevenueClient {
    fun show(activity: android.app.Activity, aboutUnlock: Boolean) {
        WingSDK.rewarded().show(activity, object : WingAdRevenueListener {
            override fun onRevenuePaid(info: WingAdRevenue) {
                android.util.Log.d("Client", listOf(info.amount, info.currency, info.impressionId,
                    info.amountUsd, info.precision, info.creativeType, aboutUnlock).toString())
            }
            override fun onReward() {}
        })
    }
}
''')
                (home/'app/revenue.pro').write_text('-keep class example.RevenueClient { *; }\n')
                with app_file.open('a') as stream:
                    stream.write('\nandroid.buildTypes.getByName("release").proguardFile("revenue.pro")\n' if dsl == 'kts'
                                 else '\nandroid.buildTypes.release.proguardFile("revenue.pro")\n')
            init = home/'fixture.init.gradle'
            selected_snapshot = Path(snapshot).resolve()
            if push or push_switch is not None:
                envelope = json.loads(selected_snapshot.read_text())
                envelope['config']['firebase']['push_enabled'] = push if push_switch is None else push_switch
                selected_snapshot = home/'push-fixture.json'
                selected_snapshot.write_text(json.dumps(envelope))
            init.write_text("allprojects { pluginManager.withPlugin('com.lumawing.sdk') { extensions.getByName('wingSdk').snapshotFile.set(file("+json.dumps(str(selected_snapshot))+")) } }")
            with init.open('a') as stream:
                stream.write("\nallprojects { pluginManager.withPlugin('com.lumawing.sdk') { tasks.register('verifyWingHost') { doLast { "
                    "assert rootProject.tasks.getByName('wingCheckUpdates').toolchains.get() == [" + json.dumps(f'{agp}:{compile_sdk}:24') + "]; "
                    "assert android.defaultConfig.targetSdk == 34; "
                    "} } } }\n")
            tasks = [':app:assembleAlphaDebug', ':app:assembleBetaDebug', ':app:verifyWingHost']
            if not debug_only and (minified or (language == 'kotlin' and dsl == 'groovy')): tasks.append(':app:assembleAlphaRelease')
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
            manifest_digests = {}
            manifest_contracts = {}
            variants = [('alphaDebug', 'false'), ('betaDebug', 'true')]
            if ':app:assembleAlphaRelease' in tasks:
                variants.append(('alphaRelease', 'false'))
            for variant, expected in variants:
                paths = list((home/f'app/build/intermediates/merged_manifests/{variant}').rglob('AndroidManifest.xml'))
                if len(paths) != 1: raise RuntimeError(f'Missing merged manifest: {name}/{variant}')
                manifest = ET.parse(paths[0]).getroot()
                manifest_digests[variant] = hashlib.sha256(ET.canonicalize(ET.tostring(manifest, encoding='unicode'), strip_text=True).encode()).hexdigest()
                manifest_contracts[variant] = manifest_contract_digest(manifest)
                value = manifest.find('application').get('{http://schemas.android.com/apk/res/android}allowBackup')
                if value != expected: raise RuntimeError(f'Host manifest preference changed: {name}/{variant}={value}')
                if manifest.find('uses-sdk').get('{http://schemas.android.com/apk/res/android}targetSdkVersion') != '34':
                    raise RuntimeError(f'Host targetSdk changed: {name}/{variant}')
                names = [node.get('{http://schemas.android.com/apk/res/android}name') for node in manifest.findall('application/provider')]
                if names.count('com.lumawing.sdk.firebase.WingFirebaseBootstrapProvider') != int(push):
                    raise RuntimeError(f'Push bootstrap registration mismatch: {name}/{variant}')
                if 'com.google.firebase.provider.FirebaseInitProvider' in names:
                    raise RuntimeError(f'Duplicate default Firebase initializer: {name}/{variant}')
                android_name = '{http://schemas.android.com/apk/res/android}name'
                handlers = [service.get(android_name) for service in manifest.findall('application/service')
                            if any(a.get(android_name) == 'com.google.firebase.MESSAGING_EVENT'
                                   for a in service.findall('intent-filter/action'))
                            and service.get(android_name) != 'com.google.firebase.messaging.FirebaseMessagingService']
                if handlers != (['example.HostMessagingService'] if push else []):
                    raise RuntimeError(f'Unexpected application FCM service: {name}/{variant}')
            apks = list((home/'app/build/outputs/apk').rglob('*.apk'))
            if len(apks) != len(variants): raise RuntimeError(f'Missing APK for {name}')
            snapshot_bytes = selected_snapshot.read_bytes()
            for apk in apks:
                with zipfile.ZipFile(apk) as archive:
                    if archive.read('assets/wing/config.json') != snapshot_bytes:
                        raise RuntimeError(f'Wing rewrote the product snapshot: {name}/{apk.name}')
                    if ('assets/wing/firebase-bootstrap.json' in archive.namelist()) != push:
                        raise RuntimeError(f'FCM bootstrap asset mismatch: {name}/{apk.name}')
            dependency_report = home/'app/build/reports/wing/alphaDebug-dependencies.txt'
            coordinates = dependency_report.read_text().splitlines()
            third_party = sorted(x for x in coordinates if not x.startswith('com.lumawing:'))
            if any(x.startswith('com.google.firebase:firebase-messaging:') for x in third_party) != push:
                raise RuntimeError(f'FCM dependency mismatch: {name}')
            if 'Missing class ' in logfile.read_text(): raise RuntimeError(f'Matrix {name} has missing classes')
            if java_target == 8 and language == 'java':
                classes = list((home/'app/build/intermediates/javac/alphaDebug').rglob('Integration.class'))
                if len(classes) != 1 or int.from_bytes(classes[0].read_bytes()[6:8], 'big') != 52:
                    raise RuntimeError('Wing changed the host Java 8 compilation target.')
            results.append(dict(language=language, dsl=dsl, agp=agp, compile_sdk=compile_sdk, java_target=java_target,
                                legacy_configuration=legacy, variants=tasks, host_manifest_preserved=True, host_target_sdk_preserved=True,
                                push_fixture=push, bootstrap_registration_verified=True, uses_conversion_listener=push,
                                internal_push=json.loads(snapshot_bytes)['config']['firebase'].get('push_enabled', False),
                                uses_revenue_listener=revenue,
                                third_party_coordinates=third_party, merged_manifest_sha256=manifest_digests,
                                manifest_contract_sha256=manifest_contracts, version=version))
            (logs/f'matrix-{name}.json').write_text(json.dumps(results[-1], indent=2)+'\n')
            print(f'matrix {name}: passed', flush=True)
    return results


if __name__ == '__main__':
    import argparse
    p=argparse.ArgumentParser(); p.add_argument('--repository', required=True); p.add_argument('--snapshot', required=True); p.add_argument('--offline', action='store_true')
    args=p.parse_args(); print(json.dumps(run_matrix(args.repository,args.snapshot,args.offline),indent=2))
