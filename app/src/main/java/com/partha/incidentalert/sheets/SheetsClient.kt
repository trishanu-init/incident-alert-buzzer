package com.partha.incidentalert.sheets

import com.partha.incidentalert.data.SheetMode
import com.partha.incidentalert.data.SheetSettings
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.KeyFactory
import java.security.Signature
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Base64

/** Thrown for errors that retrying will not fix (bad key, no access to the sheet...). */
class PermanentSheetError(message: String) : Exception(message)

/**
 * Appends one row to a Google Sheet, in one of two ways:
 *
 * - APPS_SCRIPT: POSTs JSON to an Apps Script web app bound to the sheet
 *   (see README). No Google Cloud project needed.
 * - SERVICE_ACCOUNT: calls the Sheets API `values.append` directly, signing
 *   in as a Google Cloud service account that the sheet is shared with.
 */
object SheetsClient {
    private const val SCOPE = "https://www.googleapis.com/auth/spreadsheets"
    private const val TOKEN_URL = "https://oauth2.googleapis.com/token"

    private var cachedToken: String? = null
    private var cachedTokenFor: String? = null
    private var cachedTokenExpiry = 0L

    fun append(settings: SheetSettings, row: List<String>) {
        when (settings.mode) {
            SheetMode.APPS_SCRIPT -> appendViaScript(settings.scriptUrl, row)
            SheetMode.SERVICE_ACCOUNT -> appendViaApi(settings, row)
        }
    }

    private fun appendViaScript(url: String, row: List<String>) {
        if (!url.startsWith("https://")) throw PermanentSheetError("Apps Script URL must start with https://")
        val body = JSONObject().put("row", JSONArray(row)).toString()
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            // Apps Script answers a POST with a 302 to the result page. The row
            // is already written by then, so we treat 3xx as success.
            instanceFollowRedirects = false
            connectTimeout = 15_000; readTimeout = 30_000
            setRequestProperty("Content-Type", "application/json")
        }
        conn.outputStream.use { it.write(body.toByteArray()) }
        val code = conn.responseCode
        conn.disconnect()
        checkStatus(code, "Apps Script")
    }

    private fun appendViaApi(s: SheetSettings, row: List<String>) {
        val token = accessToken(s.serviceAccountJson)
        val tab = s.tabName.ifBlank { "Sheet1" }.replace("'", "''")
        val range = URLEncoder.encode("'$tab'!A1", "UTF-8").replace("+", "%20")
        val url = "https://sheets.googleapis.com/v4/spreadsheets/${s.spreadsheetId.trim()}" +
            "/values/$range:append?valueInputOption=RAW&insertDataOption=INSERT_ROWS"
        val body = JSONObject().put("values", JSONArray().put(JSONArray(row))).toString()
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 15_000; readTimeout = 30_000
            setRequestProperty("Authorization", "Bearer $token")
            setRequestProperty("Content-Type", "application/json")
        }
        conn.outputStream.use { it.write(body.toByteArray()) }
        val code = conn.responseCode
        val err = if (code >= 400) conn.errorStream?.bufferedReader()?.readText() else null
        conn.disconnect()
        if (code == 401) cachedToken = null
        checkStatus(code, "Sheets API", err)
    }

    private fun checkStatus(code: Int, what: String, detail: String? = null) {
        when {
            code in 200..399 -> return
            code == 429 || code >= 500 -> throw IOException("$what busy ($code), will retry")
            else -> throw PermanentSheetError("$what refused the row ($code) ${detail.orEmpty().take(300)}")
        }
    }

    @Synchronized
    private fun accessToken(serviceAccountJson: String): String {
        val now = System.currentTimeMillis() / 1000
        cachedToken?.let { if (cachedTokenFor == serviceAccountJson && now < cachedTokenExpiry - 60) return it }

        val key = runCatching { JSONObject(serviceAccountJson) }.getOrNull()
            ?: throw PermanentSheetError("Service account key is not valid JSON")
        val email = key.optString("client_email").ifBlank { throw PermanentSheetError("Key has no client_email") }
        val pem = key.optString("private_key").ifBlank { throw PermanentSheetError("Key has no private_key") }

        val jwt = signJwt(email, pem, now)
        val form = "grant_type=" + URLEncoder.encode("urn:ietf:params:oauth:grant-type:jwt-bearer", "UTF-8") +
            "&assertion=" + jwt
        val conn = (URL(TOKEN_URL).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"; doOutput = true
            connectTimeout = 15_000; readTimeout = 30_000
            setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
        }
        conn.outputStream.use { it.write(form.toByteArray()) }
        val code = conn.responseCode
        val text = (if (code < 400) conn.inputStream else conn.errorStream)?.bufferedReader()?.readText().orEmpty()
        conn.disconnect()
        checkStatus(code, "Google sign-in", text)
        val resp = JSONObject(text)
        cachedToken = resp.getString("access_token")
        cachedTokenFor = serviceAccountJson
        cachedTokenExpiry = now + resp.optLong("expires_in", 3600)
        return cachedToken!!
    }

    internal fun signJwt(email: String, pem: String, nowSeconds: Long): String {
        val b64 = Base64.getUrlEncoder().withoutPadding()
        val header = b64.encodeToString("""{"alg":"RS256","typ":"JWT"}""".toByteArray())
        val claims = JSONObject()
            .put("iss", email).put("scope", SCOPE).put("aud", TOKEN_URL)
            .put("iat", nowSeconds).put("exp", nowSeconds + 3600)
        val payload = b64.encodeToString(claims.toString().toByteArray())
        val keyBytes = Base64.getMimeDecoder().decode(
            pem.replace("-----BEGIN PRIVATE KEY-----", "")
                .replace("-----END PRIVATE KEY-----", "")
                .replace("\\n", "\n")
        )
        val privateKey = runCatching {
            KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec(keyBytes))
        }.getOrElse { throw PermanentSheetError("Could not read the private key in the service account JSON") }
        val sig = Signature.getInstance("SHA256withRSA").run {
            initSign(privateKey)
            update("$header.$payload".toByteArray())
            sign()
        }
        return "$header.$payload.${b64.encodeToString(sig)}"
    }
}
