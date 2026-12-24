package com.lumawing.gradle;

import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;

public class FirebaseModulePolicyTest {
    @Test public void noMessagingKeepsExactlyTheLegacyConflictPolicy() {
        var coordinates = List.of("com.google.firebase:firebase-analytics:23.2.0",
            "com.google.firebase:firebase-storage:22.0.0", "com.google.firebase:firebase-future-helper:1.0",
            "example:firebase-auth:1.0", "com.google.firebase:firebase-auth:24.0.0",
            "com.google.firebase:firebase-firestore:26.0.0", "com.google.firebase:firebase-database:22.0.0",
            "com.google.firebase:firebase-crashlytics:20.0.0", "com.google.firebase:firebase-config:23.0.0",
            "com.google.firebase:firebase-perf:22.0.0");
        assertEquals(coordinates.subList(4, 10), FirebaseModulePolicy.INSTANCE.unsupported(coordinates));
    }
    @Test public void messagingOptInDoesNotAllowUncoordinatedFirebaseServicesOrLegacyWrappers() {
        var coordinates = List.of("com.google.firebase:firebase-analytics:23.2.0",
            "com.google.firebase:firebase-messaging:25.1.3", "com.google.firebase:firebase-installations:19.1.2",
            "com.google.firebase:firebase-storage:22.0.0", "com.google.firebase:firebase-auth:24.0.0",
            "com.google.firebase:firebase-messaging-ktx:24.0.0", "example:firebase-auth:1.0");
        assertEquals(coordinates.subList(3, 6), FirebaseModulePolicy.INSTANCE.unsupported(coordinates));
    }
}
