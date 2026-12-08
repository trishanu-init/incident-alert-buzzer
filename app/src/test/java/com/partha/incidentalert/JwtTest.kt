package com.partha.incidentalert

import com.partha.incidentalert.sheets.SheetsClient
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.KeyPairGenerator
import java.security.Signature
import java.util.Base64

class JwtTest {
    @Test fun signsAVerifiableServiceAccountJwt() {
        val kp = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.genKeyPair()
        val pem = "-----BEGIN PRIVATE KEY-----\n" +
            Base64.getMimeEncoder().encodeToString(kp.private.encoded) + "\n-----END PRIVATE KEY-----\n"
        val jwt = SheetsClient.signJwt("bot@proj.iam.gserviceaccount.com", pem, 1_000)
        val (h, p, s) = jwt.split('.')
        val claims = JSONObject(String(Base64.getUrlDecoder().decode(p)))
        assertEquals("bot@proj.iam.gserviceaccount.com", claims.getString("iss"))
        assertEquals(4600, claims.getLong("exp"))
        val ok = Signature.getInstance("SHA256withRSA").run {
            initVerify(kp.public); update("$h.$p".toByteArray()); verify(Base64.getUrlDecoder().decode(s))
        }
        assertTrue(ok)
    }
}
