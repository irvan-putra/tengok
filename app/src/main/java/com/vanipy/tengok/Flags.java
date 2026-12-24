package com.vanipy.tengok;

/**
 * Build facts behind a field instead of reading {@code BuildConfig.DEBUG} at
 * each site. A unit test runs in one build type, so a branch on
 * {@code BuildConfig.DEBUG} has a side no test in that variant can reach;
 * reading it through a field lets a test drive both sides and restore the
 * shipped default afterwards. The value is still the build type's own.
 */
public final class Flags {
    public static boolean debug = BuildConfig.DEBUG;

    private Flags() {
    }
}
