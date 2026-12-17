package com.ncerv.livetaptiktok

/**
 * Recognizes the TikTok package names already supported by LiveTap.
 * Kept isolated so package matching can be covered by JVM unit tests.
 */
object TikTokPackageMatcher {
    private const val TIKTOK_PACKAGE = "com.zhiliaoapp.musically"
    private const val TIKTOK_ALT_PACKAGE = "com.ss.android.ugc.trill"

    fun isTikTok(packageName: String?): Boolean =
        packageName == TIKTOK_PACKAGE || packageName == TIKTOK_ALT_PACKAGE
}
