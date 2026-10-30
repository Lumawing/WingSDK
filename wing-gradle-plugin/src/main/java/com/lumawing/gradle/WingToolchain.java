package com.lumawing.gradle;

import java.io.InputStream;
import java.util.List;
import java.util.Map;

/** Minimum binary/API requirements are separate from combinations exercised by release builds. */
public final class WingToolchain {
    private WingToolchain() {}

    public static String incompatibility(String agp, String gradle, int java) {
        int[] a = stable(agp), g = stable(gradle);
        if (java < 17) return "Gradle must run on JDK 17 or newer (current " + java + ").";
        if (a == null || a[0] != 8 || a[1] < 10)
            return "Wing requires stable AGP 8.10 or newer within AGP 8.x. AGP 9 and preview versions require separate adaptation.";
        if (g == null || g[0] != 8 || g[1] < 11 || (g[1] == 11 && g[2] < 1))
            return "Wing requires stable Gradle 8.11.1 or newer within Gradle 8.x.";
        if (a[1] >= 11 && g[1] < 13) return "AGP " + agp + " requires Gradle 8.13 or newer.";
        // Gradle itself validates which Java releases can run the selected Gradle distribution.
        return null;
    }

    private static int[] stable(String value) {
        if (value == null || !value.matches("[0-9]+\\.[0-9]+(?:\\.[0-9]+)?")) return null;
        try {
            String[] p = value.split("\\.");
            return new int[] {Integer.parseInt(p[0]), Integer.parseInt(p[1]), p.length == 3 ? Integer.parseInt(p[2]) : 0};
        } catch (NumberFormatException e) { return null; }
    }

    public static Map<String, Object> metadata() {
        try (InputStream input = WingToolchain.class.getResourceAsStream("/wing-compatibility.json")) {
            if (input == null) throw new IllegalStateException("Missing Wing compatibility metadata.");
            return WingReleaseClient.parseObject(input.readAllBytes());
        } catch (Exception e) { throw new IllegalStateException("Cannot read Wing compatibility metadata.", e); }
    }

    /** Exact tuples prevent combining independently supported AGP/Gradle/Java versions incorrectly. */
    public static boolean verified(Map<?, ?> metadata, String agp, String gradle, int java) {
        Object rows = metadata.get("toolchains");
        if (!(rows instanceof List)) return false;
        for (Object value : (List<?>) rows) {
            if (!(value instanceof Map)) return false;
            Map<?, ?> row = (Map<?, ?>) value;
            if (agp.equals(row.get("agp")) && gradle.equals(row.get("gradle"))
                    && row.get("java") instanceof Number && ((Number) row.get("java")).intValue() == java) return true;
        }
        return false;
    }
}
