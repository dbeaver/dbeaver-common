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
import com.dbeaver.jdbc.wrapper.JDBCWrapperLoader;
import org.jkiss.code.NotNull;
import org.junit.jupiter.api.Test;

import java.sql.SQLException;
import java.sql.SQLFeatureNotSupportedException;

import static org.junit.jupiter.api.Assertions.*;

class JDBCWrapperLoaderTest {
    @Test
    void sharesApiWithApplicationButDefinesImplementationSeparately() throws Exception {
        JDBCDriverWrapper wrapper = load("TestCompatibleWrapper");
        assertNotSame(getClass().getClassLoader(), wrapper.getClass().getClassLoader());
        assertSame(ClassLoader.getPlatformClassLoader(), wrapper.getClass().getClassLoader().getParent());
        wrapper.checkCompatibility();
    }

    @Test
    void rejectsIncompatibleImplementation() {
        SQLFeatureNotSupportedException error = assertThrows(SQLFeatureNotSupportedException.class,
            () -> load("TestIncompatibleWrapper"));
        assertEquals("Unsupported fixture version", error.getMessage());
    }

    @Test
    void reportsUnlinkableImplementationWithItsCause() {
        SQLException error = assertThrows(SQLFeatureNotSupportedException.class,
            () -> load("TestUnlinkableWrapper"));
        assertInstanceOf(NoClassDefFoundError.class, error.getCause());
    }

    @Test
    void reportsMissingImplementationWithItsCause() {
        SQLException error = assertThrows(SQLFeatureNotSupportedException.class,
            () -> load("TestMissingWrapper"));
        assertInstanceOf(ClassNotFoundException.class, error.getCause());
    }

    @Test
    void reportsConstructorFailureWithItsOriginalCause() {
        SQLException error = assertThrows(SQLFeatureNotSupportedException.class,
            () -> load("TestFailingConstructorWrapper"));
        SQLException cause = assertInstanceOf(SQLException.class, error.getCause());
        assertEquals("Fixture initialization failed", cause.getMessage());
    }

    @NotNull
    private static JDBCDriverWrapper load(@NotNull String name) throws SQLException {
        return JDBCWrapperLoader.load(JDBCDriverWrapper.class, ClassLoader.getPlatformClassLoader(),
            JDBCWrapperLoaderTest.class, "com.dbeaver.jdbc.wrapper.fixture." + name);
    }
}
