package com.lumawing.sdk.firebase

import com.google.firebase.FirebaseApp
import com.lumawing.sdk.api.WingErrorCode
import com.lumawing.sdk.core.FirebaseConfig
import com.lumawing.sdk.core.WingFailure
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE)
class FirebaseIdentityTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val identity = FirebaseConfig("1:123:android:abc", "test-key", "fixture-project", "123", null, true)
    @Before @After fun clean() { FirebaseApp.getApps(context).forEach { it.delete() } }
    @Test fun defaultFirebaseIsReadyWithoutActivityOrWingInitializationAndReused() {
        val initialized = FirebaseIdentity.ensure(context, identity)
        assertSame(initialized, FirebaseApp.getInstance())
        assertSame(initialized, FirebaseIdentity.ensure(context, identity))
        assertEquals(1, FirebaseApp.getApps(context).size)
    }
    @Test fun everyFirebaseIdentityFieldIsValidatedBeforeReuse() {
        FirebaseIdentity.ensure(context, identity)
        for (different in listOf(identity.copy(appId = "another"), identity.copy(projectId = "another"),
            identity.copy(apiKey = "another"), identity.copy(senderId = "456"))) {
            val error = assertThrows(WingFailure::class.java) { FirebaseIdentity.ensure(context, different) }
            assertEquals(WingErrorCode.CONFIG_IDENTITY_REBUILD_REQUIRED, error.wingError.error)
        }
    }
    @Test fun analyticsOnlyKeepsLegacyDefaultAppReuseAndMismatchRules() {
        val legacy = identity.copy(pushEnabled = false)
        val existing = FirebaseIdentity.ensure(context, legacy)
        assertSame(existing, FirebaseIdentity.ensure(context, legacy.copy(apiKey = "other-key", senderId = null)))
        for (different in listOf(legacy.copy(appId = "another"), legacy.copy(projectId = "another"))) {
            val error = assertThrows(WingFailure::class.java) { FirebaseIdentity.ensure(context, different) }
            assertEquals(WingErrorCode.CONFIG_IDENTITY_REBUILD_REQUIRED, error.wingError.error)
        }
    }
    @Test fun bootstrapProviderFailureDoesNotEscapeIntoHostStartup() {
        Robolectric.buildContentProvider(WingFirebaseBootstrapProvider::class.java).create().get()
        assertTrue(FirebaseApp.getApps(context).isEmpty())
    }
}
