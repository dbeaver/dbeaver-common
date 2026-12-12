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
package org.jkiss.utils;

import org.jkiss.code.Nullable;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

public final class DBeaverVersion {
    /** The Maven release version (major.minor.patch), or null when running without filtered build resources. */
    @Nullable
    public static final String CURRENT = readVersion();

    private DBeaverVersion() {
    }

    @Nullable
    private static String readVersion() {
        try (var resource = DBeaverVersion.class.getResourceAsStream("dbeaver-version.txt")) {
            if (resource == null) {
                return null;
            }
            String version = new String(resource.readAllBytes(), StandardCharsets.UTF_8).strip();
            if ("${dbeaver-version}".equals(version)) {
                return null;
            }
            if (!version.matches("[0-9]+\\.[0-9]+\\.[0-9]+")) {
                throw new IllegalStateException("Invalid DBeaver build version: " + version);
            }
            return version;
        } catch (IOException e) {
            throw new IllegalStateException("Cannot read the DBeaver build version", e);
        }
    }
}
