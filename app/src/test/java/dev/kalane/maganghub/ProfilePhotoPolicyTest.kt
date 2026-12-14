package dev.kalane.maganghub

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ProfilePhotoPolicyTest {
    private fun url(value: Any?, key: String = "photo_url") = ProfilePhotoPolicy.safeUrl(JSONObject().put(key, value))

    @Test fun acceptsOnlyHttpsImagesOnOfficialHosts() {
        assertEquals("https://monev-api.maganghub.kemnaker.go.id/a.jpg", url("https://monev-api.maganghub.kemnaker.go.id/a.jpg"))
        assertEquals("https://kemnaker.go.id/a.png", url("https://kemnaker.go.id/a.png", "avatar"))
        assertNull(url("http://monev.maganghub.kemnaker.go.id/a.jpg"))
        assertNull(url("https://evil.example.com/a.jpg"))
        assertNull("Look-alike suffix", url("https://notkemnaker.go.id/a.jpg"))
        assertNull("Look-alike prefix host", url("https://kemnaker.go.id.evil.example/a.jpg"))
        assertNull("Userinfo trick", url("https://kemnaker.go.id@evil.example/a.jpg"))
        assertNull("Custom port", url("https://monev.maganghub.kemnaker.go.id:8443/a.jpg"))
        assertNull("javascript scheme", url("javascript:alert(1)"))
        assertNull("space", url("https://kemnaker.go.id/a b.jpg"))
        assertNull(url(""))
        assertNull(url(42))
        assertNull(ProfilePhotoPolicy.safeUrl(null))
        assertNull(ProfilePhotoPolicy.safeUrl(JSONObject()))
    }

    @Test fun rejectsOversizedUrlsAndNonImageContent() {
        assertNull(url("https://kemnaker.go.id/" + "a".repeat(2100)))
        assertTrue(ProfilePhotoPolicy.imageType("image/jpeg"))
        assertTrue(ProfilePhotoPolicy.imageType("IMAGE/PNG; charset=binary"))
        assertTrue(ProfilePhotoPolicy.imageType("image/webp"))
        assertFalse(ProfilePhotoPolicy.imageType("image/svg+xml"))
        assertFalse(ProfilePhotoPolicy.imageType("text/html"))
        assertFalse(ProfilePhotoPolicy.imageType(null))
    }
}
