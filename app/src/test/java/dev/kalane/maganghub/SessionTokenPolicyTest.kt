package dev.kalane.maganghub

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.util.Base64

/** JWT claims are timing/migration hints, never proof of authorization. No live credentials. */
class SessionTokenPolicyTest {
    private fun policy(): Class<*> = try { Class.forName("dev.kalane.maganghub.SessionTokenPolicy") }
        catch (_: ClassNotFoundException) { fail("Native session renewal policy is missing"); throw AssertionError() }
    private fun jwt(claims: JSONObject) = "eyJhbGciOiJub25lIn0." + Base64.getUrlEncoder().withoutPadding().encodeToString(claims.toString().toByteArray()) + ".fixture"
    private fun due(token: String, now: Long = 1000L): Boolean = policy().getMethod("needsRefresh", String::class.java, Long::class.javaPrimitiveType).invoke(null, token, now) as Boolean
    @Test fun onlyBoundedNumericExpiryTriggersPreflightAndMalformedTokensStayOpaque() {
        assertTrue(due(jwt(JSONObject().put("exp", 1059))))
        assertTrue(due(jwt(JSONObject().put("exp", 1060))))
        assertFalse(due(jwt(JSONObject().put("exp", 1061))))
        assertFalse(due(jwt(JSONObject().put("exp", "1"))))
        assertFalse(due(jwt(JSONObject().put("sub", "fixture-owner"))))
        assertFalse(due("opaque-fixture"))
        assertFalse(due("x." + "a".repeat(20_000) + ".x"))
    }
    @Test fun legacyIdentityContinuityRequiresBothSameIssuerAndSubject() {
        fun same(a: String, b: String) = policy().getMethod("sameIdentity", String::class.java, String::class.java).invoke(null, a, b) as Boolean
        val a = jwt(JSONObject().put("iss", "fixture-issuer").put("sub", "fixture-owner"))
        assertTrue(same(a, jwt(JSONObject().put("iss", "fixture-issuer").put("sub", "fixture-owner").put("exp", 9999))))
        assertFalse(same(a, jwt(JSONObject().put("iss", "other-issuer").put("sub", "fixture-owner"))))
        assertFalse(same(a, jwt(JSONObject().put("iss", "fixture-issuer").put("sub", "other-owner"))))
        assertFalse(same(a, "opaque-fixture"))
        assertFalse(same(jwt(JSONObject()), jwt(JSONObject())))
    }
}
