package com.example.wristgestures.update

/** The two apps, with the name each has in the published build. */
enum class App(internal val field: String) {
    PHONE("phone"),
    WATCH("watch");

    val downloadUrl get() = "$BASE_URL/wrist-gestures-$field.apk"
}

/** A published build of one app. [sha256] is the fingerprint its download has to match. */
data class Release(val build: Int, val sha256: String) {
    companion object {
        const val URL = "$BASE_URL/release.txt"

        /** Reads the file that .github/scripts/publish.sh writes. Throws [IllegalArgumentException] if it's broken. */
        fun decode(text: String, app: App): Release {
            val fields = text.lines().filter { '=' in it }.associate { it.substringBefore('=') to it.substringAfter('=').trim() }
            val sha256 = fields[app.field].orEmpty()
            require(Regex("[0-9a-f]{64}").matches(sha256)) { "No fingerprint for ${app.field}" }
            return Release(fields["build"].orEmpty().toInt(), sha256)
        }
    }
}

private const val BASE_URL = "https://github.com/kevinjconnorsjr/watch-app/releases/download/latest-build"
