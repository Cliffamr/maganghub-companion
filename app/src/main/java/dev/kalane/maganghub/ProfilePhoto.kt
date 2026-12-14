package dev.kalane.maganghub

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL

/** Accepts only an HTTPS image URL on an official kemnaker.go.id host. The profile field name is unverified; absence is normal. */
internal object ProfilePhotoPolicy {
    const val MAX_BYTES = 2_097_152
    private val keys = listOf("photo_url", "photo", "avatar_url", "avatar", "profile_photo_url", "profile_picture", "image_url")

    fun safeUrl(profile: JSONObject?): String? {
        if (profile == null) return null
        for (key in keys) {
            val url = (profile.opt(key) as? String)?.trim() ?: continue
            if (url.isEmpty() || url.length > 2048 || url.any { it.isISOControl() || it == ' ' }) continue
            val uri = runCatching { URI(url) }.getOrNull() ?: continue
            val host = uri.host?.lowercase() ?: continue
            if (uri.scheme != "https" || uri.userInfo != null || (uri.port != -1 && uri.port != 443)) continue
            if (host == "kemnaker.go.id" || host.endsWith(".kemnaker.go.id")) return url
        }
        return null
    }

    fun imageType(contentType: String?): Boolean {
        val type = contentType?.substringBefore(';')?.trim()?.lowercase() ?: return false
        return type == "image/jpeg" || type == "image/png" || type == "image/webp"
    }
}

/** Anonymous, bounded, memory-only fetch. No token or cookie is sent and nothing is written to disk. */
internal object ProfilePhotoLoader {
    fun fetch(url: String): Bitmap? = try {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 8_000
            connection.readTimeout = 8_000
            connection.requestMethod = "GET"
            if (connection.responseCode != 200 || !ProfilePhotoPolicy.imageType(connection.contentType)) null else {
                val output = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                connection.inputStream.use { input ->
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        output.write(buffer, 0, count)
                        if (output.size() > ProfilePhotoPolicy.MAX_BYTES) throw java.io.IOException("Photo too large")
                    }
                }
                decode(output.toByteArray())
            }
        } finally { connection.disconnect() }
    } catch (_: Exception) { null }

    private fun decode(bytes: ByteArray): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0 || bounds.outWidth > 8192 || bounds.outHeight > 8192) return null
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= 256 && bounds.outHeight / (sample * 2) >= 256) sample *= 2
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
    }
}
