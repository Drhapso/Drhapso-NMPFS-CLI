package com.drhapso.nmpfs

import com.drhapso.nmpfs.core.AppUpdater
import com.drhapso.nmpfs.core.UpdateApkAsset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File

class AppUpdaterTest {

    @Test
    fun selectApkAsset_prefersDeviceAbiThenUniversal() {
        val apks = mapOf(
            "arm64-v8a" to UpdateApkAsset("https://example.com/arm64.apk", "aaa"),
            "armeabi-v7a" to UpdateApkAsset("https://example.com/armv7.apk", "bbb"),
            "universal" to UpdateApkAsset("https://example.com/universal.apk", "ccc"),
        )
        assertEquals("arm64-v8a", AppUpdater.selectApkAsset(apks, listOf("arm64-v8a", "armeabi-v7a"))?.first)
        assertEquals("armeabi-v7a", AppUpdater.selectApkAsset(apks, listOf("armeabi-v7a"))?.first)
        assertEquals("universal", AppUpdater.selectApkAsset(apks, listOf("mips64"))?.first)
    }

    @Test
    fun parseManifest_readsFullSchema() {
        val raw = """
            {
              "versionCode": 2,
              "versionName": "1.1.0",
              "changelog": "Mejoras varias",
              "telegramUrl": "https://t.me/nmpfs_app/12",
              "releasePageUrl": "https://github.com/Drhapso/Drhapso-NMPFS-CLI/releases/tag/v1.1.0",
              "apks": {
                "arm64-v8a": {
                  "url": "https://github.com/Drhapso/Drhapso-NMPFS-CLI/releases/download/v1.1.0/NMPFS-v1.1.0-arm64-v8a.apk",
                  "sha256": "ABCDEF"
                }
              }
            }
        """.trimIndent()
        val info = AppUpdater.parseManifest(raw, supportedAbis = listOf("arm64-v8a"))
        assertNotNull(info)
        assertEquals(2, info?.versionCode)
        assertEquals("1.1.0", info?.versionName)
        assertEquals("https://t.me/nmpfs_app/12", info?.telegramUrl)
        assertEquals("arm64-v8a", info?.selectedAbi)
        assertEquals("abcdef", info?.sha256)
    }

    @Test
    fun parseManifest_returnsNullForInvalidJson() {
        assertNull(AppUpdater.parseManifest("{broken"))
    }

    @Test
    fun sha256Hex_computesExpectedDigest() {
        val tmp = File.createTempFile("nmpfs_sha_", ".bin")
        try {
            tmp.writeText("nmpfs")
            assertEquals(
                "db974177dab8990fe89ff04a3881be920f841a06b4267a8d6797612d7c9d2371",
                AppUpdater.sha256Hex(tmp),
            )
        } finally {
            tmp.delete()
        }
    }
}
