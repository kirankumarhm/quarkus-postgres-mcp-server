package com.example.mcp.tool;

import com.example.mcp.service.PostgresService;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.quarkiverse.mcp.server.Tool;
import io.quarkiverse.mcp.server.ToolArg;
import jakarta.inject.Singleton;

/**
 * MCP tools exposing safe, read-only PostgreSQL schema inspection and querying.
 *
 * <p>Exposed automatically over both Streamable HTTP ({@code /mcp}) and {@code stdio}
 * transports depending on the active Quarkus profile.</p>
 */
@Singleton
public class PostgresMcpTools {

    private final PostgresService postgresService;
    private final ObjectMapper objectMapper;

    public PostgresMcpTools(PostgresService postgresService, ObjectMapper objectMapper) {
        this.postgresService = postgresService;
        this.objectMapper = objectMapper;
    }

    @Tool(name = "list_schemas", description = "List all non-system PostgreSQL schemas")
    public String listSchemas() {
        return toJson(postgresService.listSchemas());
    }

    @Tool(name = "list_tables", description = "List tables and views in a PostgreSQL schema with estimated row counts")
    public String listTables(
            @ToolArg(description = "PostgreSQL schema name (defaults to 'public')", defaultValue = "public")
            String schema) {
        return toJson(postgresService.listTables(schema));
    }

    @Tool(name = "describe_table", description = "Describe columns, types, nullability, primary keys, and foreign keys for a table")
    public String describeTable(
            @ToolArg(description = "PostgreSQL schema name (defaults to 'public')", defaultValue = "public")
            String schema,
            @ToolArg(description = "Table or view name to inspect")
            String table) {
        return toJson(postgresService.describeTable(schema, table));
    }

    @Tool(name = "query_readonly", description = "Execute a single read-only SQL query (SELECT, WITH, or EXPLAIN) with row limit and timeout")
    public String queryReadOnly(
            @ToolArg(description = "Single read-only SQL statement (SELECT, WITH, or EXPLAIN)")
            String sql,
            @ToolArg(description = "Optional maximum rows to return (capped by db.mcp.max-row-limit)", required = false)
            Integer maxRows) {
        return toJson(postgresService.queryReadOnly(sql, maxRows));
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(value);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Failed to serialize MCP tool response to JSON", ex);
        }
    }
}
