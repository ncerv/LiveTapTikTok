package com.ncerv.livetaptiktok

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TikTokPackageMatcherTest {
    @Test
    fun recognizesTheTikTokPackagesAlreadySupported() {
        assertTrue(TikTokPackageMatcher.isTikTok("com.zhiliaoapp.musically"))
        assertTrue(TikTokPackageMatcher.isTikTok("com.ss.android.ugc.trill"))
    }

    @Test
    fun rejectsOtherAndUnknownPackages() {
        assertFalse(TikTokPackageMatcher.isTikTok("com.ncerv.livetaptiktok"))
        assertFalse(TikTokPackageMatcher.isTikTok("com.android.systemui"))
        assertFalse(TikTokPackageMatcher.isTikTok(null))
        assertFalse(TikTokPackageMatcher.isTikTok(""))
    }
}
