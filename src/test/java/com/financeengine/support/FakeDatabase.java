package com.financeengine.support;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import javax.sql.DataSource;

/** Answers as a database of any name, so the guard can be tested without connecting to it. */
final class FakeDatabase {

    private final DataSource dataSource = mock(DataSource.class);
    private final Connection connection = mock(Connection.class);
    private final Statement statement = mock(Statement.class);
    private final PreparedStatement lockStatement = mock(PreparedStatement.class);
    private final ResultSet lockResult = mock(ResultSet.class);

    FakeDatabase(String name) throws SQLException {
        ResultSet nameResult = mock(ResultSet.class);
        when(nameResult.next()).thenReturn(true);
        when(nameResult.getString(1)).thenReturn(name);
        when(statement.executeQuery("select current_database()")).thenReturn(nameResult);
        when(connection.createStatement()).thenReturn(statement);
        when(connection.prepareStatement(anyString())).thenReturn(lockStatement);
        when(lockStatement.executeQuery()).thenReturn(lockResult);
        when(lockResult.next()).thenReturn(true);
        when(dataSource.getConnection()).thenReturn(connection);
        lockIsFree(true);
    }

    void lockIsFree(boolean free) throws SQLException {
        when(lockResult.getBoolean(1)).thenReturn(free);
    }

    DataSource dataSource() {
        return dataSource;
    }

    Connection connection() {
        return connection;
    }

    Statement statement() {
        return statement;
    }
}
