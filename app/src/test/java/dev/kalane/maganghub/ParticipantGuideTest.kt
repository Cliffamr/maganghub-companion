package dev.kalane.maganghub

import java.io.File
import java.lang.reflect.InvocationTargetException
import java.security.MessageDigest
import java.util.Base64
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** Published first-party participant manual only; no accounts, credentials or production API. */
class ParticipantGuideTest {
    private fun type(): Class<*> = try { Class.forName("dev.kalane.maganghub.ParticipantGuide") }
    catch (_: ClassNotFoundException) { fail("Panduan Peserta native belum diimplementasikan"); error("unreachable") }
    private fun guide(): Any {
        val type = type() // Reflection fails on the missing feature before reading its future asset.
        val asset = listOf(File("src/main/assets/participant-guide.json"), File("app/src/main/assets/participant-guide.json"))
            .first { it.isFile }.readText()
        return type.getDeclaredConstructor(String::class.java).newInstance(asset)
    }
    @Suppress("UNCHECKED_CAST") private fun rows(value: Any, method: String, vararg args: String): List<Any> =
        value.javaClass.getMethod(method, *Array(args.size) { String::class.java }).invoke(value, *args) as List<Any>
    private fun text(value: Any, name: String): String = value.javaClass.getMethod("get$name").invoke(value) as String

    @Test fun participantOnlyPublishedManualSupportsTopicAndBodySearchOffline() {
        val guide = guide()
        val topics = rows(guide, "getTopics")
        assertEquals(15, topics.size)
        assertEquals("pengantar", text(topics.first(), "Id"))
        assertEquals("Mulai di sini", text(topics.first(), "Title"))
        assertEquals("Membaca pengumuman", text(topics.last(), "Title"))
        assertTrue(topics.any { text(it, "Group") == "Akun, panduan, dan keluar" && text(it, "Title") == "Setelah keluar" })
        val allText = topics.joinToString("\n") { text(it, "Content") }
        assertTrue(allText.contains("Versi 2026.10.03"))
        assertTrue(allText.contains("maksimum 50 MiB"))
        assertFalse(allText.contains("# Panduan Mentor"))
        assertFalse(allText.contains("# Panduan Operator"))
        assertFalse(allText.contains("# Panduan Supervisi"))
        assertFalse(allText.contains("# Panduan PPK"))
        assertTrue(rows(guide, "search", "  UANG  saku ").isNotEmpty())
        val hits = rows(guide, "search", "snackbar biru")
        assertTrue(hits.isNotEmpty())
        assertTrue(hits.any { text(it, "Excerpt").contains("snackbar biru", ignoreCase = true) })
        assertTrue(rows(guide, "search", "").isEmpty())
        assertTrue(rows(guide, "search", "kata-tidak-ada-di-panduan").isEmpty())
    }

    @Test fun embeddedPublicFilesAreCompleteHashedAndCannotOpenArbitraryUrls() {
        val guide = guide()
        val path = listOf(File("src/main/assets/participant-guide.json"), File("app/src/main/assets/participant-guide.json")).first { it.isFile }
        val asset = JSONObject(path.readText())
        val markdown = asset.getString("markdown")
        val hash = MessageDigest.getInstance("SHA-256").digest(markdown.toByteArray()).joinToString("") { "%02x".format(it) }
        assertEquals("aa4e477481685f48e3bb7ac1a6cf2bd55ce45ef5aadff5c00429a7ffa4e61836", hash)
        val image = guide.javaClass.getMethod("imageBytes", String::class.java)
        val links = Regex("!\\[[^]]*]\\(([^)]+)\\)").findAll(markdown).map { it.groupValues[1] }.toList()
        assertEquals(28, links.size)
        for (link in links) {
            val bytes = image.invoke(guide, link) as ByteArray
            assertTrue(bytes.size > 100)
            assertEquals("PNG", bytes.copyOfRange(1, 4).toString(Charsets.US_ASCII))
        }
        val pdf = guide.javaClass.getMethod("pdfBytes").invoke(guide) as ByteArray
        assertEquals("%PDF-", pdf.copyOfRange(0, 5).toString(Charsets.US_ASCII))
        assertEquals(Base64.getDecoder().decode(asset.getJSONObject("pdf").getString("base64")).toList(), pdf.toList())
        for (bad in listOf("https://evil.example/participant-home.png", "../../participant-home.png", "file:///participant-home.png", "participant-home.png?access_token=fixture")) {
            try { image.invoke(guide, bad); fail("Untrusted image path accepted") }
            catch (error: InvocationTargetException) { assertTrue(error.cause is IllegalArgumentException) }
        }
        asset.put("role", "mentor")
        try { type().getDeclaredConstructor(String::class.java).newInstance(asset.toString()); fail("Non-participant manual accepted") }
        catch (error: InvocationTargetException) { assertTrue(error.cause is IllegalArgumentException) }
    }
}
