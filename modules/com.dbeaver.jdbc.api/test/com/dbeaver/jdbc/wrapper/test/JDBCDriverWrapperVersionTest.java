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
package com.dbeaver.jdbc.wrapper.test;

import com.dbeaver.jdbc.wrapper.JDBCDriverWrapper;
import org.junit.jupiter.api.Test;

import java.sql.SQLFeatureNotSupportedException;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class JDBCDriverWrapperVersionTest {
    @Test
    void acceptsH2BaselineAndNewerMajorReleases() {
        for (String version : List.of("1.4.200", "2.5.252", "3.0.0")) {
            assertDoesNotThrow(
                () -> JDBCDriverWrapper.checkVersion("H2 result-set construction", version, "1.4.200", null), version);
        }
    }

    @Test
    void acceptsOracleGssBaselineAndNewerMajorReleases() {
        for (String version : List.of("19.3.0.0.0", "21.1.0.0.0", "23.26.4.0.0", "26.1")) {
            assertDoesNotThrow(
                () -> JDBCDriverWrapper.checkVersion("Oracle Kerberos GSS credentials", version, "19.3", null), version);
        }
    }

    @Test
    void acceptsAlloyDbNamedConnectorBaselineAndNewerMajorReleases() {
        for (String version : List.of("0.2.0", "1.4.1", "2.0.0")) {
            assertDoesNotThrow(
                () -> JDBCDriverWrapper.checkVersion("AlloyDB named connector credentials", version, "0.2.0", null), version);
        }
    }

    @Test
    void rejectsVersionsBelowTheRequiredFeatureBaseline() {
        assertThrows(SQLFeatureNotSupportedException.class,
            () -> JDBCDriverWrapper.checkVersion("H2 result-set construction", "1.4.199", "1.4.200", null));
        assertThrows(SQLFeatureNotSupportedException.class,
            () -> JDBCDriverWrapper.checkVersion("Oracle Kerberos GSS credentials", "19.2", "19.3", null));
        assertThrows(SQLFeatureNotSupportedException.class,
            () -> JDBCDriverWrapper.checkVersion("AlloyDB named connector credentials", "0.1.2", "0.2.0", null));
    }

    @Test
    void enforcesAnExplicitExclusiveUpperBound() throws Exception {
        JDBCDriverWrapper.checkVersion("example feature", "1.9", "1.0", "2.0");
        for (String version : List.of("2", "2.0.0", "2.1", "10.0")) {
            SQLFeatureNotSupportedException error = assertThrows(SQLFeatureNotSupportedException.class,
                () -> JDBCDriverWrapper.checkVersion("example feature", version, "1.0", "2.0"));
            assertTrue(error.getMessage().contains("[1.0, 2.0)"));
            assertTrue(error.getMessage().contains(version));
        }
    }

    @Test
    void rejectsPrereleasesBelowTheMinimumRelease() {
        assertThrows(SQLFeatureNotSupportedException.class,
            () -> JDBCDriverWrapper.checkVersion("example feature", "1.2.3-beta", "1.2.3", null));
    }

    @Test
    void treatsBuildMetadataAsReleaseEquivalent() {
        assertDoesNotThrow(
            () -> JDBCDriverWrapper.checkVersion("example feature", "1.2.3+build.7", "1.2.3", null));
        assertDoesNotThrow(
            () -> JDBCDriverWrapper.checkVersion("example feature", "1.2.3", "1.2.3+build.7", null));
        assertThrows(SQLFeatureNotSupportedException.class,
            () -> JDBCDriverWrapper.checkVersion("example feature", "2.0+build.7", "1.0", "2.0"));
        assertThrows(SQLFeatureNotSupportedException.class,
            () -> JDBCDriverWrapper.checkVersion("example feature", "2.0", "1.0", "2.0+build.7"));
    }

    @Test
    void preservesPrereleaseOrderingWhenBuildMetadataIsPresent() {
        assertThrows(SQLFeatureNotSupportedException.class,
            () -> JDBCDriverWrapper.checkVersion("example feature", "1.2.3-beta+build.7", "1.2.3", null));
        assertDoesNotThrow(
            () -> JDBCDriverWrapper.checkVersion("example feature", "1.2.3-beta+build.7", "1.2.3-beta", null));
    }

    @Test
    void convertsParserFailuresToCompatibilityErrors() {
        for (String version : List.of("1-+", "1++", "1-a+")) {
            SQLFeatureNotSupportedException error = assertThrows(SQLFeatureNotSupportedException.class,
                () -> JDBCDriverWrapper.checkVersion("example feature", version, "1.0", null));
            assertInstanceOf(IllegalArgumentException.class, error.getCause());
            assertTrue(error.getMessage().contains(version));
        }
    }

    @Test
    void reportsMissingOrMalformedVersionMetadata() {
        assertThrows(SQLFeatureNotSupportedException.class,
            () -> JDBCDriverWrapper.checkVersion("example feature", null, "1.0", null));
        for (String version : List.of("", "unknown", "1..2", "1.", "-1.0")) {
            SQLFeatureNotSupportedException error = assertThrows(SQLFeatureNotSupportedException.class,
                () -> JDBCDriverWrapper.checkVersion("example feature", version, "1.0", null));
            assertTrue(error.getMessage().contains("example feature"));
        }
    }
}
