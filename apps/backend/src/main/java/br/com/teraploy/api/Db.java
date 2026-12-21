package br.com.teraploy.api;

import org.springframework.jdbc.core.ColumnMapRowMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.*;
import java.util.*;
import java.util.function.Supplier;

@Component
final class Db {
    private final JdbcTemplate jdbc;
    private final TransactionTemplate transactions;
    private final TransactionTemplate reads;
    private static final ColumnMapRowMapper ROWS =
            new ColumnMapRowMapper() {
                @Override
                protected String getColumnKey(String column) {
                    var name = new StringBuilder();
                    for (String part : column.split("_")) {
                        if (name.isEmpty()) name.append(part);
                        else
                            name.append(Character.toUpperCase(part.charAt(0)))
                                    .append(part.substring(1));
                    }
                    return name.toString();
                }

                @Override
                protected Object getColumnValue(ResultSet rs, int index) throws SQLException {
                    Object value = super.getColumnValue(rs, index);
                    if (value instanceof java.sql.Array array)
                        return List.of((String[]) array.getArray());
                    if (value instanceof Timestamp time) return time.toInstant();
                    return value;
                }
            };

    Db(JdbcTemplate jdbc, TransactionTemplate transactions) {
        this.jdbc = jdbc;
        this.transactions = transactions;
        this.reads = new TransactionTemplate(transactions.getTransactionManager());
        this.reads.setReadOnly(true);
        this.reads.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
    }

    List<Map<String, Object>> all(String sql, Object... args) {
        return jdbc.query(sql, ROWS, args);
    }

    Map<String, Object> one(String sql, Object... args) {
        return all(sql, args).stream().findFirst().orElse(null);
    }

    int update(String sql, Object... args) {
        return jdbc.update(sql, args);
    }

    <T> T write(Supplier<T> work) {
        return transactions.execute(
                transaction -> {
                    jdbc.queryForList("select pg_advisory_xact_lock(41823)::text");
                    return work.get();
                });
    }

    <T> T read(Supplier<T> work) {
        return reads.execute(status -> work.get());
    }

    <T> T tx(Supplier<T> work) {
        return transactions.execute(status -> work.get());
    }

    void audit(
            String request,
            String actor,
            String team,
            String target,
            String action,
            String result) {
        update(
                """
                insert into audit_event(id,request_id,actor_id,team_id,target_id,action,result)
                values (?,?,?,?,?,?,?)
                """,
                Api.newId(),
                request,
                actor,
                team,
                target,
                action,
                result);
    }

    static String str(Map<String, Object> row, String key) {
        return (String) row.get(key);
    }

    static boolean flag(Map<String, Object> row, String key) {
        return Boolean.TRUE.equals(row.get(key));
    }

    static int num(Map<String, Object> row, String key) {
        return ((Number) row.get(key)).intValue();
    }

    @SuppressWarnings("unchecked")
    static List<String> strings(Map<String, Object> row, String key) {
        return (List<String>) row.get(key);
    }
}
