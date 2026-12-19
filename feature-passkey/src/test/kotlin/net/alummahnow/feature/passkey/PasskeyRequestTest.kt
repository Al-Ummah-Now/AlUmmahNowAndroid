package net.alummahnow.feature.passkey

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** The options JSON as Auth sends it (@simplewebauthn/server 13), and what the diagnostics may show. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class PasskeyRequestTest {
    private val registration = """
        {"challenge":"_Bz75KofVp43kLhRbwQpH-ZU3-SWYF7KYJG1SCOumUU","rp":{"name":"Al Ummah Now","id":"example.com"},
        "user":{"id":"M2YwYTFiMmMtMTExMS0yMjIy","name":"a@example.test","displayName":"a@example.test"},
        "pubKeyCredParams":[{"alg":-7,"type":"public-key"},{"alg":-257,"type":"public-key"}],"timeout":120000,
        "attestation":"none","excludeCredentials":[{"id":"AAECAwQ","transports":["hybrid","internal","smart-card"],"type":"public-key"},
        {"id":"BQYHCAk","transports":["cable"],"type":"public-key"}],
        "authenticatorSelection":{"residentKey":"required","requireResidentKey":true,"userVerification":"required"},
        "extensions":{"credProps":true},"hints":[]}
    """.trimIndent()

    private val signIn =
        """{"rpId":"example.com","challenge":"XtatTe8ai_QmvCNjc_L0mTTlidXsVtHMhtMAnR_IlDk","allowCredentials":[],"timeout":120000,"userVerification":"required"}"""

    @Test fun `registration options lose only what providers may refuse`() {
        val out = JSONObject(PasskeyRequest.sanitize(registration))
        assertFalse(out.has("hints"))
        val exclude = out.getJSONArray("excludeCredentials")
        assertEquals("""["hybrid","internal"]""", exclude.getJSONObject(0).getJSONArray("transports").toString())
        assertFalse(exclude.getJSONObject(1).has("transports"))
        assertEquals("BQYHCAk", exclude.getJSONObject(1).getString("id"))
        val original = JSONObject(registration)
        for (key in listOf(
            "challenge",
            "rp",
            "user",
            "pubKeyCredParams",
            "timeout",
            "attestation",
            "authenticatorSelection",
            "extensions"
        )) {
            assertEquals(key, original.get(key).toString(), out.get(key).toString())
        }
    }

    @Test fun `options that need nothing removed pass through untouched`() {
        assertSame(signIn, PasskeyRequest.sanitize(signIn))
        val nonEmptyHints = """{"rpId":"example.com","challenge":"abc","hints":["client-device"]}"""
        assertSame(nonEmptyHints, PasskeyRequest.sanitize(nonEmptyHints))
        assertSame("not json", PasskeyRequest.sanitize("not json"))
    }

    @Test fun `rp id from either ceremony`() {
        assertEquals("example.com", PasskeyRequest.rpId(registration))
        assertEquals("example.com", PasskeyRequest.rpId(signIn))
        assertNull(PasskeyRequest.rpId("""{"challenge":"abc"}"""))
        assertNull(PasskeyRequest.rpId("""{"rpId":"a@example.test"}"""))
        assertNull(PasskeyRequest.rpId("nope"))
    }

    @Test fun `provider messages lose ids emails and url paths`() {
        assertEquals("RP ID cannot be validated.", PasskeyRequest.scrub("RP ID cannot be validated."))
        assertEquals(
            "No passkey for <email> (<id>) at https://example.com",
            PasskeyRequest.scrub("No passkey for private@example.test (AAECAwQFBgcICQoLDA0ODw) at https://example.com/u/123?x=1")
        )
        assertNull(PasskeyRequest.scrub("  "))
        assertNull(PasskeyRequest.scrub(null))
        val long = PasskeyRequest.scrub("word ".repeat(100))!!
        assertEquals(160, long.length)
        assertTrue(long.endsWith("…"))
    }

    @Test fun `short fingerprint of a known input`() {
        // SHA-256("abc") = BA7816BF 8F01CFEA … B00361A3 96177A9C B410FF61 F20015AD
        assertEquals("BA:78:16:BF…15:AD", PasskeyRequest.shortFingerprint("abc".toByteArray()))
    }

    @Test fun `app signer is a short SHA-256 fingerprint`() {
        val signer = PasskeyRequest.appSigner(RuntimeEnvironment.getApplication())
        if (signer != null) assertTrue(signer, Regex("^([0-9A-F]{2}:){3}[0-9A-F]{2}…[0-9A-F]{2}:[0-9A-F]{2}$").matches(signer))
    }
}
