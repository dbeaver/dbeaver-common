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
import org.jkiss.code.Nullable;
import org.jkiss.utils.oauth.OAuthUtils;

import java.io.IOException;
import java.net.URI;
import java.util.Objects;

/**
 * A browser on another machine cannot reach the local loopback listener. Suspend at the
 * authorization boundary, then let a fresh connection exchange the code using its own client.
 * No connection thread, JDBC lock or callback server is kept alive during user interaction.
 */
public final class OAuthBrowserSession {
    private static final ThreadLocal<OAuthBrowserSession> CURRENT = new ThreadLocal<>();

    private OAuthCodeHandler request;
    private String state;
    private String callback;
    private String verifier;
    private String code;
    private boolean consumed;
    private boolean exchanged;

    @Nullable
    public static OAuthBrowserSession current() {
        return CURRENT.get();
    }

    /** Bind only around the operation which may request authorization, including its JDBC worker. */
    @NotNull
    public static Scope bind(@Nullable OAuthBrowserSession session) {
        var previous = CURRENT.get();
        if (session == null) {
            CURRENT.remove();
        } else {
            CURRENT.set(session);
        }
        return () -> {
            if (previous == null) {
                CURRENT.remove();
            } else {
                CURRENT.set(previous);
            }
        };
    }

    public interface Scope extends AutoCloseable {
        @Override
        void close();
    }

    @Nullable
    public synchronized String provider() {
        return request == null ? null : URI.create(request.authUrl).getHost();
    }

    @NotNull
    public synchronized String start(@NotNull String redirectUri, @NotNull String newState) throws IOException {
        if (request == null || consumed || code != null || newState.isBlank()) {
            throw new IOException("No pending OAuth request");
        }
        validateEndpoint(redirectUri);
        var newVerifier = OAuthUtils.generateCodeVerifier();
        String url = request.externalAuthorizationUrl(redirectUri, newState, OAuthUtils.generateCodeChallenge(newVerifier));
        validateEndpoint(url);
        if (!URI.create(url).getRawAuthority().equals(URI.create(request.authUrl).getRawAuthority())) {
            throw new IOException("Unexpected authorization server");
        }
        callback = redirectUri;
        state = newState;
        verifier = newVerifier;
        return url;
    }

    public synchronized boolean isPending(@NotNull String returnedState) {
        return !consumed && code == null && returnedState.equals(state);
    }

    public synchronized boolean complete(@NotNull String returnedState, @NotNull String authorizationCode) {
        if (!isPending(returnedState) || authorizationCode.isBlank()) {
            return false;
        }
        code = authorizationCode;
        return true;
    }

    public synchronized boolean wasExchanged() {
        return exchanged;
    }

    @NotNull
    <T> T authorize(@NotNull OAuthCodeHandler handler, @NotNull OAuthCodeHandler.TokenExchanger<T> exchange)
        throws IOException, InterruptedException {
        String value;
        synchronized (this) {
            if (request == null && !consumed) {
                validateEndpoint(handler.authUrl);
                validateEndpoint(handler.tokenURL);
                request = handler;
                throw new IOException("External OAuth authorization required");
            }
            if (consumed || code == null || handler.getClass() != request.getClass()
                || !handler.clientId.equals(request.clientId) || !Objects.equals(handler.secretId, request.secretId)
                || !handler.authUrl.equals(request.authUrl) || !handler.tokenURL.equals(request.tokenURL)
                || !Objects.equals(handler.scope, request.scope)) {
                throw new IOException("OAuth request is no longer available");
            }
            value = code;
            code = null;
            consumed = true;
        }
        try {
            T result = exchange.exchange(value, verifier, callback);
            synchronized (this) {
                exchanged = true;
            }
            return result;
        } finally {
            synchronized (this) {
                verifier = null;
                request = null;
            }
        }
    }

    private static void validateEndpoint(@NotNull String url) throws IOException {
        try {
            URI uri = URI.create(url);
            if ("https".equalsIgnoreCase(uri.getScheme()) && uri.getHost() != null
                && uri.getRawUserInfo() == null && uri.getRawFragment() == null) {
                return;
            }
        } catch (IllegalArgumentException ignored) {
            // URI parsing errors can contain sensitive query parameters.
        }
        throw new IOException("Expected a secure OAuth endpoint");
    }
}
