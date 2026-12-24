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

package org.jkiss.utils.xml;

import com.sun.net.httpserver.HttpServer;
import org.jkiss.code.NotNull;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mockito;

import java.io.StringReader;
import java.net.InetSocketAddress;
import java.util.concurrent.atomic.AtomicInteger;
import javax.xml.XMLConstants;
import javax.xml.transform.TransformerConfigurationException;
import javax.xml.transform.TransformerException;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMResult;
import javax.xml.transform.stream.StreamSource;

import static org.junit.jupiter.api.Assertions.*;

class XMLUtilsTest {
    @Test
    void deniesExternalAccess() throws Exception {
        TransformerFactory factory = XMLUtils.newSecureTransformerFactory();
        assertTrue(factory.getFeature(XMLConstants.FEATURE_SECURE_PROCESSING));
        assertEquals("", factory.getAttribute(XMLConstants.ACCESS_EXTERNAL_DTD));
        assertEquals("", factory.getAttribute(XMLConstants.ACCESS_EXTERNAL_STYLESHEET));
    }

    @ParameterizedTest
    @ValueSource(strings = {XMLConstants.ACCESS_EXTERNAL_DTD, XMLConstants.ACCESS_EXTERNAL_STYLESHEET})
    void rejectsUnsupportedRestrictions(@NotNull String attribute) {
        TransformerFactory factory = Mockito.mock(TransformerFactory.class);
        var failure = new IllegalArgumentException(attribute);
        Mockito.doThrow(failure).when(factory).setAttribute(attribute, "");
        try (var provider = Mockito.mockStatic(TransformerFactory.class)) {
            provider.when(TransformerFactory::newInstance).thenReturn(factory);
            XMLException error = assertThrows(XMLException.class, XMLUtils::newSecureTransformerFactory);
            assertSame(failure, error.getCause());
        }
    }

    @Test
    void doesNotFetchExternalDtdOrStylesheet() throws Exception {
        AtomicInteger requests = new AtomicInteger();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            requests.incrementAndGet();
            try (exchange) {
                exchange.sendResponseHeaders(404, -1);
            }
        });
        server.start();
        try {
            String url = "http://127.0.0.1:" + server.getAddress().getPort() + "/";
            TransformerFactory factory = XMLUtils.newSecureTransformerFactory();
            var transformer = factory.newTransformer();
            String xml = "<!DOCTYPE doc SYSTEM '" + url + "external.dtd'><doc/>";
            assertThrows(TransformerException.class, () ->
                transformer.transform(new StreamSource(new StringReader(xml)), new DOMResult()));
            for (String directive : new String[] {"import", "include"}) {
                String stylesheet = """
                    <xsl:stylesheet version="1.0" xmlns:xsl="http://www.w3.org/1999/XSL/Transform">
                        <xsl:%s href="%sexternal.xsl"/>
                    </xsl:stylesheet>
                    """.formatted(directive, url);
                assertThrows(TransformerConfigurationException.class, () ->
                    factory.newTransformer(new StreamSource(new StringReader(stylesheet))));
            }
            assertEquals(0, requests.get());
        } finally {
            server.stop(0);
        }
    }
}
