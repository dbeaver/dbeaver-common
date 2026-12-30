/*
 * DBeaver - Universal Database Manager
 * Copyright (C) 2010-2026 DBeaver Corp and others
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.jkiss.utils.oauth.code;

import org.jkiss.code.NotNull;
import org.jkiss.utils.oauth.OAuthUtils;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

class OAuthBrowserSessionTest {
    private static final String CALLBACK = "https://account.example.org/auth/callback";

    @Test
    void defersBrowserAndExchangesOnceOnAnotherWorker() throws Exception {
        var browser = new OAuthBrowserSession();
        var handler = handler("client");
        try (var ignored = OAuthBrowserSession.bind(browser)) {
            assertThrows(IOException.class, handler::authorize);
            assertEquals("login.example.org", browser.provider());
        }
        assertNull(OAuthBrowserSession.current());
        assertThrows(IOException.class, () -> browser.start("http://localhost", "state"));
        var url = browser.start(CALLBACK, "state");
        assertNull(handler.getState());
        assertTrue(url.contains("redirect_uri=" + URLEncoder.encode(CALLBACK, StandardCharsets.UTF_8)));
        assertTrue(url.contains("client_id=client"));
        assertTrue(url.contains("state=state"));
        assertTrue(url.contains("code_challenge_method=S256"));
        assertFalse(url.contains("client-secret"));
        assertFalse(url.contains("code_verifier"));
        assertFalse(browser.complete("other", "code"));
        assertTrue(browser.complete("state", "code"));
        assertFalse(browser.complete("state", "replay"));
        var executor = java.util.concurrent.Executors.newSingleThreadExecutor();
        try {
            assertEquals("token", executor.submit(() -> {
                try (var ignored = OAuthBrowserSession.bind(browser)) {
                    assertThrows(IOException.class, () -> handler("different").authorize());
                    assertFalse(browser.wasExchanged());
                    return handler("client").authorize((code, verifier, redirect) -> {
                        assertEquals("code", code);
                        assertEquals(CALLBACK, redirect);
                        assertTrue(url.contains("code_challenge=" + OAuthUtils.generateCodeChallenge(verifier)));
                        return "token";
                    }, () -> false);
                }
            }).get());
            assertNull(executor.submit(OAuthBrowserSession::current).get());
        } finally {
            executor.shutdownNow();
        }
        assertTrue(browser.wasExchanged());
        try (var ignored = OAuthBrowserSession.bind(browser)) {
            assertThrows(IOException.class, handler::authorize);
        }
    }

    @Test
    void failureConsumesCodeWithoutRecordingSuccess() throws Exception {
        var browser = new OAuthBrowserSession();
        try (var ignored = OAuthBrowserSession.bind(browser)) {
            var handler = handler("client");
            assertThrows(IOException.class, handler::authorize);
            browser.start(CALLBACK, "first");
            browser.start(CALLBACK, "second");
            assertFalse(browser.complete("first", "code"));
            assertTrue(browser.complete("second", "code"));
            assertThrows(IOException.class, () -> handler.authorize((code, verifier, uri) -> {
                throw new IOException("exchange failed");
            }, () -> false));
            assertFalse(browser.wasExchanged());
            assertThrows(IOException.class, handler::authorize);
        }
    }

    @NotNull
    private static OAuthCodeHandler handler(@NotNull String client) {
        return OAuthCodeHandler.builder().withClientId(client).withSecretId("client-secret")
            .withAuthUrl("https://login.example.org/authorize").withTokenUrl("https://login.example.org/token").build();
    }
}
