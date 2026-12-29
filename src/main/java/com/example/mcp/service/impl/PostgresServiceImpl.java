package com.example.mcp.service.impl;

import com.example.mcp.config.DbMcpConfig;
import com.example.mcp.model.DbModels.ColumnInfo;
import com.example.mcp.model.DbModels.ForeignKeyInfo;
import com.example.mcp.model.DbModels.QueryResult;
import com.example.mcp.model.DbModels.TableDescription;
import com.example.mcp.model.DbModels.TableSummary;
import com.example.mcp.service.PostgresService;
import com.example.mcp.util.SqlGuard;
import io.agroal.api.AgroalDataSource;
import jakarta.enterprise.context.ApplicationScoped;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * JDBC implementation of {@link PostgresService} backed by Quarkus Agroal connection pooling.
 */
@ApplicationScoped
public class PostgresServiceImpl implements PostgresService {

    private static final String DEFAULT_SCHEMA = "public";
    private static final String LIST_SCHEMAS_SQL = """
            SELECT schema_name
            FROM information_schema.schemata
            WHERE schema_name NOT IN ('pg_catalog', 'information_schema')
              AND schema_name NOT LIKE 'pg_toast%'
            ORDER BY schema_name
            """;

    private static final String LIST_TABLES_SQL = """
            SELECT
                t.table_schema,
                t.table_name,
                t.table_type,
                c.reltuples::bigint AS estimated_rows
            FROM information_schema.tables t
            LEFT JOIN pg_class c ON c.relname = t.table_name
            LEFT JOIN pg_namespace n ON n.oid = c.relnamespace AND n.nspname = t.table_schema
            WHERE t.table_schema = ?
            ORDER BY t.table_name
            """;

    private static final String DESCRIBE_COLUMNS_SQL = """
            SELECT
                c.column_name,
                c.data_type,
                (c.is_nullable = 'YES') AS is_nullable,
                c.column_default,
                EXISTS (
                    SELECT 1
                    FROM information_schema.table_constraints tc
                    JOIN information_schema.key_column_usage kcu
                      ON tc.constraint_name = kcu.constraint_name
                     AND tc.table_schema = kcu.table_schema
                    WHERE tc.constraint_type = 'PRIMARY KEY'
                      AND tc.table_schema = c.table_schema
                      AND tc.table_name = c.table_name
                      AND kcu.column_name = c.column_name
                ) AS is_primary_key
            FROM information_schema.columns c
            WHERE c.table_schema = ?
              AND c.table_name = ?
            ORDER BY c.ordinal_position
            """;

    private static final String DESCRIBE_FKS_SQL = """
            SELECT
                kcu.column_name,
                ccu.table_schema AS referenced_schema,
                ccu.table_name AS referenced_table,
                ccu.column_name AS referenced_column
            FROM information_schema.table_constraints tc
            JOIN information_schema.key_column_usage kcu
              ON tc.constraint_name = kcu.constraint_name
             AND tc.table_schema = kcu.table_schema
            JOIN information_schema.constraint_column_usage ccu
              ON ccu.constraint_name = tc.constraint_name
             AND ccu.table_schema = tc.table_schema
            WHERE tc.constraint_type = 'FOREIGN KEY'
              AND tc.table_schema = ?
              AND tc.table_name = ?
            ORDER BY kcu.column_name
            """;

    private final AgroalDataSource dataSource;
    private final DbMcpConfig config;

    public PostgresServiceImpl(AgroalDataSource dataSource, DbMcpConfig config) {
        this.dataSource = dataSource;
        this.config = config;
    }

    @Override
    public List<String> listSchemas() {
        List<String> schemas = new ArrayList<>();
        try (Connection conn = dataSource.getConnection();
             PreparedStatement stmt = conn.prepareStatement(LIST_SCHEMAS_SQL);
             ResultSet rs = stmt.executeQuery()) {
            while (rs.next()) {
                schemas.add(rs.getString("schema_name"));
            }
            return schemas;
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to list schemas: " + ex.getMessage(), ex);
        }
    }

    @Override
    public List<TableSummary> listTables(String schema) {
        String schemaName = SqlGuard.validateIdentifier(
                schema == null || schema.isBlank() ? DEFAULT_SCHEMA : schema, "schema");
        List<TableSummary> tables = new ArrayList<>();

        try (Connection conn = dataSource.getConnection();
             PreparedStatement stmt = conn.prepareStatement(LIST_TABLES_SQL)) {
            stmt.setString(1, schemaName);
            try (ResultSet rs = stmt.executeQuery()) {
                while (rs.next()) {
                    long est = rs.getLong("estimated_rows");
                    Long estimatedRows = rs.wasNull() ? null : est;
                    tables.add(new TableSummary(
                            rs.getString("table_schema"),
                            rs.getString("table_name"),
                            rs.getString("table_type"),
                            estimatedRows));
                }
            }
            return tables;
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to list tables in schema '" + schemaName + "': " + ex.getMessage(), ex);
        }
    }

    @Override
    public TableDescription describeTable(String schema, String table) {
        String schemaName = SqlGuard.validateIdentifier(
                schema == null || schema.isBlank() ? DEFAULT_SCHEMA : schema, "schema");
        String tableName = SqlGuard.validateIdentifier(table, "table");

        try (Connection conn = dataSource.getConnection()) {
            List<ColumnInfo> columns = fetchColumns(conn, schemaName, tableName);
            List<ForeignKeyInfo> foreignKeys = fetchForeignKeys(conn, schemaName, tableName);
            return new TableDescription(schemaName, tableName, columns, foreignKeys);
        } catch (SQLException ex) {
            throw new IllegalStateException(
                    "Failed to describe table '" + schemaName + "." + tableName + "': " + ex.getMessage(), ex);
        }
    }

    @Override
    public QueryResult queryReadOnly(String sql, Integer maxRows) {
        String safeSql = SqlGuard.validateReadOnlySql(sql);
        int requested = (maxRows == null) ? config.defaultRowLimit() : maxRows;
        int effectiveLimit = Math.max(1, Math.min(requested, config.maxRowLimit()));
        long timeoutMs = config.queryTimeoutSeconds() * 1000L;

        try (Connection conn = dataSource.getConnection()) {
            conn.setAutoCommit(false);
            conn.setReadOnly(true);
            try (Statement guardStmt = conn.createStatement()) {
                guardStmt.execute("SET LOCAL TRANSACTION READ ONLY");
                guardStmt.execute("SET LOCAL statement_timeout = " + timeoutMs);
            }

            try (Statement queryStmt = conn.createStatement()) {
                queryStmt.setQueryTimeout(config.queryTimeoutSeconds());
                queryStmt.setMaxRows(effectiveLimit + 1);

                try (ResultSet rs = queryStmt.executeQuery(safeSql)) {
                    ResultSetMetaData meta = rs.getMetaData();
                    int columnCount = meta.getColumnCount();
                    List<String> columns = new ArrayList<>(columnCount);
                    for (int i = 1; i <= columnCount; i++) {
                        columns.add(meta.getColumnLabel(i));
                    }

                    List<Map<String, Object>> rows = new ArrayList<>();
                    boolean truncated = false;
                    while (rs.next()) {
                        if (rows.size() >= effectiveLimit) {
                            truncated = true;
                            break;
                        }
                        Map<String, Object> row = new LinkedHashMap<>(columnCount);
                        for (int i = 1; i <= columnCount; i++) {
                            Object value = rs.getObject(i);
                            row.put(columns.get(i - 1), value == null ? null : normalizeValue(value));
                        }
                        rows.add(row);
                    }
                    conn.rollback();
                    return new QueryResult(columns, rows, rows.size(), truncated);
                }
            } finally {
                try {
                    conn.rollback();
                } catch (SQLException ignored) {
                    // Connection is closing back to pool
                }
            }
        } catch (SQLException ex) {
            throw new IllegalStateException("Read-only query failed: " + ex.getMessage(), ex);
        }
    }

    private List<ColumnInfo> fetchColumns(Connection conn, String schemaName, String tableName) throws SQLException {
        List<ColumnInfo> columns = new ArrayList<>();
        try (PreparedStatement stmt = conn.prepareStatement(DESCRIBE_COLUMNS_SQL)) {
            stmt.setString(1, schemaName);
            stmt.setString(2, tableName);
            try (ResultSet rs = stmt.executeQuery()) {
                while (rs.next()) {
                    columns.add(new ColumnInfo(
                            rs.getString("column_name"),
                            rs.getString("data_type"),
                            rs.getBoolean("is_nullable"),
                            rs.getString("column_default"),
                            rs.getBoolean("is_primary_key")));
                }
            }
        }
        return columns;
    }

    private List<ForeignKeyInfo> fetchForeignKeys(Connection conn, String schemaName, String tableName) throws SQLException {
        List<ForeignKeyInfo> foreignKeys = new ArrayList<>();
        try (PreparedStatement stmt = conn.prepareStatement(DESCRIBE_FKS_SQL)) {
            stmt.setString(1, schemaName);
            stmt.setString(2, tableName);
            try (ResultSet rs = stmt.executeQuery()) {
                while (rs.next()) {
                    foreignKeys.add(new ForeignKeyInfo(
                            rs.getString("column_name"),
                            rs.getString("referenced_schema"),
                            rs.getString("referenced_table"),
                            rs.getString("referenced_column")));
                }
            }
        }
        return foreignKeys;
    }

    private Object normalizeValue(Object value) {
        if (value instanceof Number || value instanceof Boolean || value instanceof String) {
            return value;
        }
        return value.toString();
    }
}
