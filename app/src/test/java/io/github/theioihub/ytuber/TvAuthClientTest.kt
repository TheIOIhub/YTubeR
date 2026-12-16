package io.github.theioihub.ytuber

import io.github.theioihub.ytuber.api.tvauth.parseClientIdentity
import io.github.theioihub.ytuber.api.tvauth.parseDeviceCode
import io.github.theioihub.ytuber.api.tvauth.parseOAuthError
import io.github.theioihub.ytuber.api.tvauth.parseTokenResponse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TvAuthClientTest {

    // YouTube.js Constants.OAUTH.REGEX.CLIENT_IDENTITY, verified live 2026-12-16:
    // in minified base.js the secret is the next quoted string after clientId:"...".
    @Test
    fun `parseClientIdentity extracts id and secret from minified base js`() {
        val js = """var x={clientId:"861556708454-abc.apps.googleusercontent.com",foo:"FAKESECRET_fakesecret12",bar:1};"""
        assertEquals(
            Pair("861556708454-abc.apps.googleusercontent.com", "FAKESECRET_fakesecret12"),
            parseClientIdentity(js)
        )
    }

    @Test
    fun `parseClientIdentity returns null when absent`() {
        assertNull(parseClientIdentity("var x={};"))
    }

    @Test
    fun `parseDeviceCode maps server fields`() {
        val json = """{"device_code":"DEV","user_code":"JLH-QFH-CVCG","verification_url":"https://www.google.com/device","expires_in":1800,"interval":5}"""
        val code = parseDeviceCode(json)
        assertEquals("DEV", code?.deviceCode)
        assertEquals("JLH-QFH-CVCG", code?.userCode)
        assertEquals("https://www.google.com/device", code?.verificationUrl)
        assertEquals(1800, code?.expiresIn)
        assertEquals(5, code?.interval)
    }

    @Test
    fun `parseDeviceCode returns null on error body`() {
        assertNull(parseDeviceCode("""{"error":"invalid_scope"}"""))
    }

    @Test
    fun `parseTokenResponse converts expires_in to absolute expiry`() {
        val json = """{"access_token":"AT","refresh_token":"RT","expires_in":69188,"token_type":"Bearer"}"""
        val tokens = parseTokenResponse(json, nowEpochSec = 1000L)
        assertEquals("AT", tokens?.accessToken)
        assertEquals("RT", tokens?.refreshToken)
        assertEquals(1000L + 69188L, tokens?.expiresAtEpochSec)
    }

    @Test
    fun `parseTokenResponse allows missing refresh token on refresh`() {
        val json = """{"access_token":"AT2","expires_in":3600}"""
        val tokens = parseTokenResponse(json, nowEpochSec = 0L)
        assertEquals("AT2", tokens?.accessToken)
        assertNull(tokens?.refreshToken)
    }

    @Test
    fun `parseOAuthError reads error and error_code fields`() {
        assertEquals("authorization_pending", parseOAuthError("""{"error":"authorization_pending"}"""))
        assertEquals("expired_token", parseOAuthError("""{"error_code":"expired_token"}"""))
        assertNull(parseOAuthError("""{"access_token":"AT"}"""))
    }
}
