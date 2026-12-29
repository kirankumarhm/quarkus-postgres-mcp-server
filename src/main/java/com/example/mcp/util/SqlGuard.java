package com.example.mcp.util;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Stateless SQL safety validator enforcing single-statement read-only queries
 * and safe PostgreSQL identifier patterns.
 *
 * <p>Paired with {@code SET LOCAL TRANSACTION READ ONLY} and {@code statement_timeout}
 * inside PostgreSQL for defense-in-depth.</p>
 */
public final class SqlGuard {

    private static final int MAX_IDENTIFIER_LENGTH = 63;

    private static final Set<String> ALLOWED_START_KEYWORDS = Set.of("SELECT", "WITH", "EXPLAIN");

    private static final Set<String> FORBIDDEN_KEYWORDS = Set.of(
            "INSERT", "UPDATE", "DELETE", "DROP", "ALTER", "TRUNCATE", "CREATE", "GRANT", "REVOKE",
            "COPY", "VACUUM", "REINDEX", "CALL", "DO", "LOCK", "MERGE", "SET", "RESET", "COMMENT",
            "SECURITY", "PREPARE", "EXECUTE", "DEALLOCATE", "LISTEN", "NOTIFY"
    );

    private SqlGuard() {
        throw new UnsupportedOperationException("Utility class cannot be instantiated");
    }

    /**
     * Validates that the supplied SQL is a single read-only statement.
     *
     * @param rawSql SQL text supplied by the MCP client / LLM
     * @return sanitized single-statement SQL without trailing semicolon
     * @throws IllegalArgumentException if the query is empty, multi-statement, or mutating
     */
    public static String validateReadOnlySql(String rawSql) {
        if (rawSql == null || rawSql.isBlank()) {
            throw new IllegalArgumentException("SQL query must not be empty");
        }
        String trimmed = rawSql.trim();
        String stripped = stripCommentsAndLiterals(trimmed);
        String normalized = stripTrailingSemicolons(stripped.trim()).trim();

        if (normalized.isEmpty()) {
            throw new IllegalArgumentException("SQL query must contain an executable statement");
        }
        if (normalized.contains(";")) {
            throw new IllegalArgumentException("Multiple SQL statements are not allowed");
        }

        List<String> tokens = tokenizeUpper(normalized);
        if (tokens.isEmpty()) {
            throw new IllegalArgumentException("SQL query contains no recognizable keywords");
        }

        String first = tokens.getFirst();
        if (!ALLOWED_START_KEYWORDS.contains(first)) {
            throw new IllegalArgumentException(
                    "Only SELECT, WITH, and EXPLAIN read-only statements are permitted (got " + first + ")");
        }

        for (String token : tokens) {
            if (FORBIDDEN_KEYWORDS.contains(token)) {
                throw new IllegalArgumentException("Forbidden SQL keyword detected in read-only mode: " + token);
            }
        }

        return stripTrailingSemicolons(trimmed).trim();
    }

    /**
     * Validates a PostgreSQL schema or table identifier.
     *
     * @param rawIdentifier identifier name
     * @param label field label for error diagnostics
     * @return trimmed valid identifier
     * @throws IllegalArgumentException if invalid
     */
    public static String validateIdentifier(String rawIdentifier, String label) {
        if (rawIdentifier == null || rawIdentifier.isBlank()) {
            throw new IllegalArgumentException(label + " must not be empty");
        }
        String trimmed = rawIdentifier.trim();
        if (trimmed.length() > MAX_IDENTIFIER_LENGTH) {
            throw new IllegalArgumentException(label + " must not exceed " + MAX_IDENTIFIER_LENGTH + " characters");
        }
        char first = trimmed.charAt(0);
        if (!isAsciiLetter(first) && first != '_') {
            throw new IllegalArgumentException(label + " must start with an ASCII letter or underscore");
        }
        for (int i = 1; i < trimmed.length(); i++) {
            char ch = trimmed.charAt(i);
            if (!isAsciiLetter(ch) && !isAsciiDigit(ch) && ch != '_' && ch != '$') {
                throw new IllegalArgumentException(label + " contains invalid characters: " + trimmed);
            }
        }
        return trimmed;
    }

    private static String stripCommentsAndLiterals(String sql) {
        StringBuilder out = new StringBuilder(sql.length());
        int len = sql.length();
        int i = 0;

        while (i < len) {
            char ch = sql.charAt(i);
            char next = (i + 1 < len) ? sql.charAt(i + 1) : '\0';

            if (ch == '-' && next == '-') {
                i += 2;
                while (i < len && sql.charAt(i) != '\n') {
                    i++;
                }
                out.append(' ');
            } else if (ch == '/' && next == '*') {
                i += 2;
                boolean closed = false;
                while (i + 1 < len) {
                    if (sql.charAt(i) == '*' && sql.charAt(i + 1) == '/') {
                        i += 2;
                        closed = true;
                        break;
                    }
                    i++;
                }
                if (!closed) {
                    throw new IllegalArgumentException("Unterminated SQL block comment");
                }
                out.append(' ');
            } else if (ch == '\'') {
                i = skipQuoted(sql, i, '\'', "Unterminated SQL string literal");
                out.append(' ');
            } else if (ch == '"') {
                i = skipQuoted(sql, i, '"', "Unterminated quoted SQL identifier");
                out.append(' ');
            } else {
                out.append(ch);
                i++;
            }
        }
        return out.toString();
    }

    private static int skipQuoted(String sql, int start, char quote, String errorMessage) {
        int len = sql.length();
        int i = start + 1;
        while (i < len) {
            if (sql.charAt(i) == quote) {
                if (i + 1 < len && sql.charAt(i + 1) == quote) {
                    i += 2;
                    continue;
                }
                return i + 1;
            }
            i++;
        }
        throw new IllegalArgumentException(errorMessage);
    }

    private static List<String> tokenizeUpper(String input) {
        List<String> tokens = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        for (int i = 0; i < input.length(); i++) {
            char ch = input.charAt(i);
            if (isAsciiLetter(ch) || isAsciiDigit(ch) || ch == '_') {
                current.append(ch);
            } else if (!current.isEmpty()) {
                tokens.add(current.toString().toUpperCase(Locale.ROOT));
                current.setLength(0);
            }
        }
        if (!current.isEmpty()) {
            tokens.add(current.toString().toUpperCase(Locale.ROOT));
        }
        return tokens;
    }

    private static String stripTrailingSemicolons(String value) {
        int end = value.length();
        while (end > 0 && value.charAt(end - 1) == ';') {
            end--;
        }
        return value.substring(0, end);
    }

    private static boolean isAsciiLetter(char ch) {
        return (ch >= 'a' && ch <= 'z') || (ch >= 'A' && ch <= 'Z');
    }

    private static boolean isAsciiDigit(char ch) {
        return ch >= '0' && ch <= '9';
    }
}
