package com.example.wristgestures.update

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class ReleaseTest {
    private val phoneHash = "a".repeat(64)
    private val watchHash = "0123456789abcdef".repeat(4)
    private val published = "build=12\nphone=$phoneHash\nwatch=$watchHash\n"

    @Test
    fun eachAppFindsItsOwnDownload() {
        assertEquals(Release(12, phoneHash), Release.decode(published, App.PHONE))
        assertEquals(Release(12, watchHash), Release.decode(published, App.WATCH))
    }

    @Test
    fun aBrokenReleaseFileIsRejected() {
        val broken = listOf("", "Not Found", published.replace("12", "twelve"), published.replace("watch=", "clock="), "build=12\nwatch=abc")
        broken.forEach { assertFailsWith<IllegalArgumentException>(it) { Release.decode(it, App.WATCH) } }
    }
}
