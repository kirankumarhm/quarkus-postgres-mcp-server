package com.example.mcp.config;

import io.smallrye.config.ConfigMapping;
import io.smallrye.config.WithDefault;

/**
 * Type-safe configuration mapping for the read-only PostgreSQL MCP server.
 */
@ConfigMapping(prefix = "db.mcp")
public interface DbMcpConfig {

    /**
     * Maximum query execution time in seconds enforced via PostgreSQL statement_timeout.
     */
    @WithDefault("10")
    int queryTimeoutSeconds();

    /**
     * Default row limit applied when {@code maxRows} is omitted in {@code query_readonly}.
     */
    @WithDefault("100")
    int defaultRowLimit();

    /**
     * Hard upper bound on rows returned per query to protect JVM memory and LLM context size.
     */
    @WithDefault("1000")
    int maxRowLimit();
}
