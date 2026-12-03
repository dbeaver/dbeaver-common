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
package com.dbeaver.jdbc.wrapper;

import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;

import java.lang.module.ModuleDescriptor.Version;
import java.sql.SQLException;
import java.sql.SQLFeatureNotSupportedException;

/** Base contract for native JDBC adapters. Public adapter APIs must not expose native driver classes. */
public interface JDBCDriverWrapper {
    /**
     * Checks the actual driver loaded at runtime, before any operation with side effects.
     * Implementations must not open connections or register credentials here.
     * Bounds describe the required native APIs, not the version used to compile the wrapper.
     * Operations using additional native features must check their own ranges before use.
     *
     * @throws java.sql.SQLFeatureNotSupportedException if this adapter does not support the loaded driver version
     */
    void checkCompatibility() throws SQLException;

    /**
     * Checks an inclusive minimum and an optional exclusive maximum native feature version.
     * A null maximum allows newer versions, including newer major versions.
     */
    static void checkVersion(
        @NotNull String feature,
        @Nullable String actualVersion,
        @NotNull String minimumVersion,
        @Nullable String maximumVersion
    ) throws SQLFeatureNotSupportedException {
        if (actualVersion == null || !actualVersion.matches("\\d+(?:\\.\\d+)*(?:[-+].+)?")) {
            throw new SQLFeatureNotSupportedException("Cannot determine native version for " + feature + ": " + actualVersion);
        }
        Version actual;
        try {
            actual = parseVersionWithoutBuildMetadata(actualVersion);
        } catch (IllegalArgumentException e) {
            throw new SQLFeatureNotSupportedException("Cannot determine native version for " + feature + ": " + actualVersion, e);
        }
        if (actual.compareTo(parseVersionWithoutBuildMetadata(minimumVersion)) < 0
            || maximumVersion != null && actual.compareTo(parseVersionWithoutBuildMetadata(maximumVersion)) >= 0
        ) {
            throw new SQLFeatureNotSupportedException(feature + " requires native version ["
                + minimumVersion + ", " + (maximumVersion == null ? "unbounded" : maximumVersion)
                + "); loaded version " + actualVersion);
        }
    }

    @NotNull
    private static Version parseVersionWithoutBuildMetadata(@NotNull String version) {
        // Validate the full version first so malformed build suffixes are not silently discarded.
        Version parsed = Version.parse(version);
        int buildSeparator = version.indexOf('+');
        return buildSeparator < 0 ? parsed : Version.parse(version.substring(0, buildSeparator));
    }
}
