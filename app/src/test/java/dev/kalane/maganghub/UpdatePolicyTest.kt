package dev.kalane.maganghub

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** Synthetic releases only; no network. */
class UpdatePolicyTest {
    private val base = "https://github.com/Cliffamr/maganghub-companion/releases/download/"

    private fun release(tag: String, prerelease: Boolean, draft: Boolean = false, apk: Boolean = true, sums: Boolean = true,
                        apkUrl: String? = null, body: String = "# Catatan\nIsi"): JSONObject {
        val name = "magang-pengingat-${tag.removePrefix("v")}.apk"
        val assets = JSONArray()
        if (apk) assets.put(JSONObject().put("name", name).put("size", 6_800_000).put("browser_download_url", apkUrl ?: "$base$tag/$name"))
        if (sums) assets.put(JSONObject().put("name", "SHA256SUMS").put("size", 99).put("browser_download_url", "$base$tag/SHA256SUMS"))
        return JSONObject().put("tag_name", tag).put("prerelease", prerelease).put("draft", draft).put("body", body).put("assets", assets)
    }

    private fun parse(vararg releases: JSONObject) = UpdatePolicy.parse(JSONArray(releases.toList()).toString())

    @Test fun stableChannelIgnoresPrereleasesUnlessOptedIn() {
        val list = parse(release("v0.21.0-test", true), release("v0.20.0-test", false), release("v0.19.0-test", true))
        assertEquals("0.20.0", UpdatePolicy.pick(list, false, "0.19.0")?.version)
        assertEquals("0.21.0", UpdatePolicy.pick(list, true, "0.19.0")?.version)
        assertNull("Nothing newer than installed", UpdatePolicy.pick(list, false, "0.20.0"))
        assertNull(UpdatePolicy.pick(list, true, "0.21.0"))
    }

    @Test fun versionsCompareNumerically() {
        assertTrue(UpdatePolicy.newer("0.19.0", "0.18.10"))
        assertFalse(UpdatePolicy.newer("0.18.10", "0.19.0"))
        assertTrue(UpdatePolicy.newer("1.0.0", "0.99.99"))
        assertFalse(UpdatePolicy.newer("0.20.0", "0.20.0"))
        assertFalse("Installed -test suffix is ignored", UpdatePolicy.newer("0.20.0", "0.20.0-test"))
        assertEquals("0.18.10", UpdatePolicy.version("v0.18.10-test"))
        assertNull(UpdatePolicy.version("v0.18"))
        assertNull(UpdatePolicy.version("0.18.0"))
        assertNull(UpdatePolicy.version("v0.18.0-beta"))
    }

    @Test fun draftsAndIncompleteReleasesAreSkipped() {
        val list = parse(release("v0.30.0-test", false, draft = true), release("v0.29.0-test", false, apk = false),
            release("v0.28.0-test", false, sums = false), release("v0.27.0", false), release("nightly", false))
        assertEquals(listOf("0.27.0"), list.map { it.version })
    }

    @Test fun assetsOutsideThisRepoOrReleaseAreRejected() {
        val foreign = listOf(
            "https://evil.example/Cliffamr/maganghub-companion/releases/download/v0.25.0-test/magang-pengingat-0.25.0-test.apk",
            "https://github.com/someone/maganghub-companion/releases/download/v0.25.0-test/magang-pengingat-0.25.0-test.apk",
            "${base}v0.24.0-test/magang-pengingat-0.25.0-test.apk",
            "http://github.com/Cliffamr/maganghub-companion/releases/download/v0.25.0-test/magang-pengingat-0.25.0-test.apk",
        )
        for (url in foreign) assertTrue(url, parse(release("v0.25.0-test", false, apkUrl = url)).isEmpty())
        assertFalse(UpdatePolicy.allowedUrl("${base}v1/../../x.apk"))
        assertFalse(UpdatePolicy.allowedUrl("${base}v1/x.apk?redirect=1"))
        assertTrue(UpdatePolicy.allowedUrl("${base}v0.25.0-test/magang-pengingat-0.25.0-test.apk"))
    }

    @Test fun parsedReleaseKeepsPlainNotesAndAssetFields() {
        val parsed = parse(release("v0.25.0-test", true, body = "## Baru\n" + "a".repeat(700))).single()
        assertEquals("magang-pengingat-0.25.0-test.apk", parsed.apkName)
        assertEquals(6_800_000L, parsed.apkSize)
        assertEquals("${base}v0.25.0-test/SHA256SUMS", parsed.sumsUrl)
        assertTrue(parsed.prerelease)
        assertTrue("Headings lose their markers", parsed.notes.startsWith("Baru\n"))
        assertEquals(600, parsed.notes.length)
    }

    @Test fun checksumLineMustMatchTheExactAsset() {
        val hash = "dfeb637491ffe7023a35ea5796acf8f140eb1df5fe09b693ac50ce8fcba00401"
        val sums = "$hash  magang-pengingat-0.19.0-test.apk\n${"0".repeat(64)}  other.apk\n"
        assertEquals(hash, UpdatePolicy.sha256For(sums, "magang-pengingat-0.19.0-test.apk"))
        assertEquals(hash, UpdatePolicy.sha256For("$hash *magang-pengingat-0.19.0-test.apk", "magang-pengingat-0.19.0-test.apk"))
        assertNull(UpdatePolicy.sha256For(sums, "magang-pengingat-0.19.0.apk"))
        assertNull("Upper-case or short hashes are refused", UpdatePolicy.sha256For("${hash.uppercase()}  a.apk", "a.apk"))
        assertNull(UpdatePolicy.sha256For("abc  a.apk", "a.apk"))
    }
}
