package com.lumawing.gradle;

import org.junit.Test;
import java.util.*;
import static org.junit.Assert.*;

public class WingToolchainTest {
    @Test public void permitsNewerCompatibleToolsWithoutPinningOnePatch() {
        assertNull(WingToolchain.incompatibility("8.10.0", "8.11.1", 17));
        assertNull(WingToolchain.incompatibility("8.10.1", "8.13", 21));
        assertNull(WingToolchain.incompatibility("8.13.2", "8.13", 21));
        assertNull(WingToolchain.incompatibility("8.13.2", "8.14.3", 23));
    }
    @Test public void rejectsTooOldMismatchedPreviewAndUnadaptedMajorVersions() {
        assertNotNull(WingToolchain.incompatibility("8.9.3", "8.11.1", 17));
        assertNotNull(WingToolchain.incompatibility("8.10.1", "8.11", 17));
        assertNotNull(WingToolchain.incompatibility("8.13.2", "8.11.1", 21));
        assertNotNull(WingToolchain.incompatibility("8.10.1", "8.11.1", 11));
        assertNotNull(WingToolchain.incompatibility("8.13.0-beta01", "8.13", 21));
        assertNotNull(WingToolchain.incompatibility("8.10.1", "8.13-rc-1", 21));
        assertNotNull(WingToolchain.incompatibility("9.0.0", "9.3", 21));
        assertNotNull(WingToolchain.incompatibility("8.13.2", "9.3", 21));
    }
    @Test public void releaseSelectionUsesVerifiedTuplesNotCartesianProduct() {
        var release = Map.<String,Object>of("compatibility", WingToolchain.metadata());
        assertTrue(WingReleaseClient.compatible(release,"8.13",21,List.of("8.13.2:35:24")));
        assertFalse(WingReleaseClient.compatible(release,"8.11.1",21,List.of("8.13.2:35:24")));
        assertFalse(WingReleaseClient.compatible(release,"8.14.3",21,List.of("8.13.2:35:24")));
        assertFalse(WingReleaseClient.compatible(release,"8.13",21,List.of("8.13.2:34:24")));
        assertFalse(WingReleaseClient.compatible(release,"8.13",21,List.of("8.13.2:35:23")));
        assertFalse(WingReleaseClient.compatible(release,"8.13",21,List.of("8.13.2:35:24", "8.11.1:35:24")));
    }
    @Test public void legacyReleaseMetadataRemainsStrict() {
        var release = Map.<String,Object>of("compatibility", WingReleaseClientTest.compatibility());
        assertTrue(WingReleaseClient.compatible(release,"8.11.1",17,List.of("8.10.1:36:24")));
        assertFalse(WingReleaseClient.compatible(release,"8.11.1",21,List.of("8.10.1:36:24")));
        assertFalse(WingReleaseClient.compatible(release,"8.11.1",17,List.of("8.10.1:35:24")));
    }
    @Test public void invalidTuplesNeverPermitUpdates() {
        var c = new HashMap<>(WingToolchain.metadata());
        for (Object rows : List.of(List.of(), List.of("bad"), "bad")) {
            c.put("toolchains", rows);
            assertFalse(WingReleaseClient.compatible(Map.of("compatibility",c),"8.11.1",17,List.of("8.10.1:36:24")));
        }
        assertFalse(WingReleaseClient.compatible(Map.of("compatibility",WingToolchain.metadata()),"8.13",21,List.of("8.13.2:bad:24")));
    }
}
