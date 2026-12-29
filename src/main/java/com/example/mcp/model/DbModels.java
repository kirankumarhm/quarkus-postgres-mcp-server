package com.example.mcp.model;

import java.util.List;
import java.util.Map;

/**
 * Immutable domain records returned by the PostgreSQL MCP tools.
 */
public final class DbModels {

    private DbModels() {
        throw new UnsupportedOperationException("Holder class cannot be instantiated");
    }

    public record TableSummary(
            String schema,
            String name,
            String tableType,
            Long estimatedRows
    ) {
    }

    public record ColumnInfo(
            String name,
            String dataType,
            boolean nullable,
            String defaultValue,
            boolean primaryKey
    ) {
    }

    public record ForeignKeyInfo(
            String columnName,
            String referencedSchema,
            String referencedTable,
            String referencedColumn
    ) {
    }

    public record TableDescription(
            String schema,
            String table,
            List<ColumnInfo> columns,
            List<ForeignKeyInfo> foreignKeys
    ) {
    }

    public record QueryResult(
            List<String> columns,
            List<Map<String, Object>> rows,
            int rowCount,
            boolean truncated
    ) {
    }
}
