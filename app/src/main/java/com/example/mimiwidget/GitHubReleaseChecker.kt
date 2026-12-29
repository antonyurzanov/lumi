package com.example.mimiwidget

import org.json.JSONObject
import java.net.URI
import java.net.URL
import javax.net.ssl.HttpsURLConnection

data class ReleaseUpdate(
    val latestVersion: String,
    val releasePageUrl: String,
    val isNewer: Boolean
)

object GitHubReleaseChecker {
    private const val LATEST_RELEASE_API =
        "https://api.github.com/repos/antonyurzanov/lumi/releases/latest"
    private val versionPattern = Regex("""^v?(\d+)\.(\d+)\.(\d+)(?:[-+].*)?$""")

    fun check(currentVersion: String): ReleaseUpdate {
        val current = parseVersion(currentVersion)
            ?: throw IllegalArgumentException("Не удалось распознать установленную версию")
        val connection = (URL(LATEST_RELEASE_API).openConnection() as HttpsURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = REQUEST_TIMEOUT_MILLIS
            readTimeout = REQUEST_TIMEOUT_MILLIS
            useCaches = false
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "Lumi-Android")
        }

        try {
            val responseCode = connection.responseCode
            if (responseCode !in 200..299) {
                throw IllegalStateException("GitHub вернул ответ $responseCode")
            }

            val release = connection.inputStream.bufferedReader(Charsets.UTF_8).use {
                JSONObject(it.readText())
            }
            val tagName = release.getString("tag_name")
            val latest = parseVersion(tagName)
                ?: throw IllegalStateException("Не удалось распознать версию релиза")
            val releasePageUrl = release.getString("html_url")
            val releaseUri = URI(releasePageUrl)
            require(
                releaseUri.scheme == "https" &&
                    releaseUri.host == "github.com" &&
                    releaseUri.path.startsWith("/antonyurzanov/lumi/releases/tag/")
            ) {
                "Некорректная ссылка на релиз"
            }

            return ReleaseUpdate(
                latestVersion = tagName.removePrefix("v"),
                releasePageUrl = releasePageUrl,
                isNewer = compareVersions(latest, current) > 0
            )
        } finally {
            connection.disconnect()
        }
    }

    private fun parseVersion(value: String): List<Int>? {
        val match = versionPattern.matchEntire(value) ?: return null
        val major = match.groupValues[1].toIntOrNull() ?: return null
        val minor = match.groupValues[2].toIntOrNull() ?: return null
        val patch = match.groupValues[3].toIntOrNull() ?: return null
        return listOf(major, minor, patch)
    }

    private fun compareVersions(left: List<Int>, right: List<Int>): Int {
        for (index in 0..2) {
            val comparison = left[index].compareTo(right[index])
            if (comparison != 0) return comparison
        }
        return 0
    }

    private const val REQUEST_TIMEOUT_MILLIS = 8_000
}
