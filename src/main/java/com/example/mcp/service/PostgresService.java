package com.example.mcp.service;

import com.example.mcp.model.DbModels.QueryResult;
import com.example.mcp.model.DbModels.TableDescription;
import com.example.mcp.model.DbModels.TableSummary;
import java.util.List;

/**
 * Service contract for safe read-only PostgreSQL introspection and querying.
 */
public interface PostgresService {

    /**
     * Lists non-system PostgreSQL schemas.
     */
    List<String> listSchemas();

    /**
     * Lists tables and views within the given schema (defaults to {@code public}).
     */
    List<TableSummary> listTables(String schema);

    /**
     * Returns columns, nullability, defaults, primary keys, and foreign keys for a table.
     */
    TableDescription describeTable(String schema, String table);

    /**
     * Executes a single read-only SQL statement inside a {@code READ ONLY} transaction
     * with row limits and statement timeout enforced.
     */
    QueryResult queryReadOnly(String sql, Integer maxRows);
}
