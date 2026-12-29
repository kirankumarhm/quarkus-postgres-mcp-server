package com.example.mcp.util;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class SqlGuardTest {

    @Test
    @DisplayName("should allow SELECT, WITH, and EXPLAIN statements")
    void shouldAllowReadOnlyStatements() {
        assertThat(SqlGuard.validateReadOnlySql("SELECT id, name FROM city LIMIT 5;"))
                .isEqualTo("SELECT id, name FROM city LIMIT 5");
        assertThat(SqlGuard.validateReadOnlySql("WITH top AS (SELECT * FROM city) SELECT * FROM top"))
                .startsWith("WITH top");
        assertThat(SqlGuard.validateReadOnlySql("EXPLAIN SELECT * FROM country WHERE code = 'IND'"))
                .startsWith("EXPLAIN");
    }

    @Test
    @DisplayName("should ignore forbidden keywords inside quoted string literals")
    void shouldIgnoreKeywordsInLiterals() {
        String sql = "SELECT name FROM city WHERE name = 'DROP TABLE users; DELETE'";
        assertThat(SqlGuard.validateReadOnlySql(sql)).isEqualTo(sql);
    }

    @Test
    @DisplayName("should block mutating and multi-statement queries")
    void shouldBlockUnsafeQueries() {
        assertThatThrownBy(() -> SqlGuard.validateReadOnlySql("DELETE FROM city WHERE id = 1"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> SqlGuard.validateReadOnlySql("DROP TABLE city"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> SqlGuard.validateReadOnlySql("SELECT 1; DROP TABLE city"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> SqlGuard.validateReadOnlySql(
                "WITH x AS (DELETE FROM city RETURNING *) SELECT * FROM x"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> SqlGuard.validateReadOnlySql("/* unterminated SELECT 1"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("should validate schema and table identifiers safely")
    void shouldValidateIdentifiers() {
        assertThat(SqlGuard.validateIdentifier("public", "schema")).isEqualTo("public");
        assertThat(SqlGuard.validateIdentifier("countrylanguage", "table")).isEqualTo("countrylanguage");
        assertThatThrownBy(() -> SqlGuard.validateIdentifier("city; DROP TABLE x", "table"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> SqlGuard.validateIdentifier("123bad", "table"))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
