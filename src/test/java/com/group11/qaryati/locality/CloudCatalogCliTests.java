package com.group11.qaryati.locality;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CloudCatalogCliTests {
    @Test
    void reportPathRejectsRootsAndRequiresANewFileInAnExistingDirectory(@TempDir Path directory) throws Exception {
        Path report = directory.resolve("review.json");
        assertEquals(report, CloudCatalogCli.newReportPath(report));
        assertThrows(IllegalArgumentException.class, () -> CloudCatalogCli.newReportPath(directory.getRoot()));
        assertThrows(IllegalArgumentException.class, () -> CloudCatalogCli.newReportPath(directory.resolve("missing/review.json")));
        Files.createFile(report);
        assertThrows(IllegalArgumentException.class, () -> CloudCatalogCli.newReportPath(report));
    }

    @Test
    void inspectAcceptsFalseOrUnavailableBackendTlsStatisticsAfterVerifiedConnection() throws SQLException {
        var connection = mock(Connection.class);
        var identity = mock(Statement.class);
        var metadata = mock(ResultSet.class);
        var statistic = mock(Statement.class);
        var value = mock(ResultSet.class);
        when(connection.createStatement()).thenReturn(identity, statistic, identity, statistic);
        when(identity.executeQuery(anyString())).thenReturn(metadata);
        when(metadata.next()).thenReturn(true);
        when(metadata.getString("db")).thenReturn("expected");
        when(metadata.getBoolean("read_only")).thenReturn(true);
        when(statistic.executeQuery(anyString())).thenReturn(value).thenThrow(new SQLException("fixture", "42501"));
        when(value.next()).thenReturn(true);
        when(value.getObject(1)).thenReturn(false);

        assertDoesNotThrow(() -> CloudCatalogCli.printDatabaseIdentity(connection, "expected", true));
        assertDoesNotThrow(() -> CloudCatalogCli.printDatabaseIdentity(connection, "expected", true));
    }

    @Test
    void inspectStillRequiresTheExpectedDatabaseAndAReadOnlySession() throws SQLException {
        var connection = mock(Connection.class);
        var statement = mock(Statement.class);
        var metadata = mock(ResultSet.class);
        when(connection.createStatement()).thenReturn(statement);
        when(statement.executeQuery(anyString())).thenReturn(metadata);
        when(metadata.next()).thenReturn(true);
        when(metadata.getString("db")).thenReturn("expected");

        assertEquals("3D000", assertThrows(SQLException.class,
                () -> CloudCatalogCli.printDatabaseIdentity(connection, "other", true)).getSQLState());
        assertEquals("25000", assertThrows(SQLException.class,
                () -> CloudCatalogCli.printDatabaseIdentity(connection, "expected", true)).getSQLState());
    }
}
