package com.air.nc5dev.util;

import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * 以空格和常见编码分隔符拆词，按完整匹配、前缀、包含、多词匹配排序。
 * Split on spaces and common identifier separators. Rank exact, prefix, substring, then token matches.
 */
public final class NcSearchQuery {
    private static final Pattern SEPARATORS = Pattern.compile("[\\s\\p{Z}_./\\\\:\\-]+");
    private final String text;
    private final String compact;
    private final List<String> terms;
    private final List<String> sqlTerms;

    public NcSearchQuery(String input) {
        text = Objects.toString(input, "").strip().toLowerCase(Locale.ROOT);
        compact = SEPARATORS.matcher(text).replaceAll("");
        List<String> parts = Arrays.stream(SEPARATORS.split(text)).filter(token -> !token.isEmpty())
                .distinct().collect(Collectors.toList());
        terms = parts.isEmpty() && !text.isEmpty() ? List.of(text) : parts;
        sqlTerms = Arrays.stream(text.split("[\\s\\p{Z}]+")).filter(token -> !token.isEmpty())
                .distinct().collect(Collectors.toList());
    }

    public boolean isEmpty() {
        return text.isEmpty();
    }

    public int score(Object... values) {
        return scoreTerms(false, values);
    }

    public int scoreTerms(boolean anyTerm, Object... values) {
        if (isEmpty()) return 0;
        int best = -1;
        String[] labels = new String[values.length];
        for (int i = 0; i < values.length; i++) {
            String value = labels[i] = Objects.toString(values[i], "").strip().toLowerCase(Locale.ROOT);
            if (value.equals(text)) return 100;
            if (value.startsWith(text)) best = Math.max(best, 80);
            else if (value.contains(text)) best = Math.max(best, 65);
            if (compact.isEmpty() || value.isEmpty()) continue;
            String folded = SEPARATORS.matcher(value).replaceAll("");
            if (folded.equals(compact)) best = Math.max(best, 90);
            else if (folded.startsWith(compact)) best = Math.max(best, 75);
            else if (folded.contains(compact)) best = Math.max(best, 60);
        }
        if (best >= 0) return best;
        long count =
                terms.stream().filter(token -> Arrays.stream(labels).anyMatch(label -> label.contains(token))).count();
        return (anyTerm ? count > 0 : count == terms.size()) ? 40 : -1;
    }

    // 数据库列名来自各后端的固定 SQL，用户输入统一通过绑定参数传入。
    // Callers supply fixed column names; every user-supplied term is bound as a parameter.
    public String sqlFilter(String... columns) {
        String group = Arrays.stream(columns).map(column -> "lower(" + column + ") like ? escape '!'")
                .collect(Collectors.joining(" or ", "(", ")"));
        String filter = sqlTerms.stream().map(term -> group).collect(Collectors.joining(" and "));
        return hasFoldedRank() ? "((" + filter + ") or " + rankGroup(columns, true, " like ? escape '!'") + ")" :
                filter;
    }

    public String sqlRank(String... columns) {
        String rank = "case when " + rankGroup(columns, false, "=?") + " then 0";
        if (hasFoldedRank()) rank += " when " + rankGroup(columns, true, "=?") + " then 1";
        rank += " when " + rankGroup(columns, false, " like ? escape '!'") + " then 2";
        if (hasFoldedRank()) rank += " when " + rankGroup(columns, true, " like ? escape '!'") + " then 3";
        return rank + " else 4 end, ";
    }

    public int bindTerms(PreparedStatement statement, int index, int columnCount) throws SQLException {
        for (String term : sqlTerms) {
            String pattern = "%" + escapeLike(term) + "%";
            for (int column = 0; column < columnCount; column++) statement.setString(index++, pattern);
        }
        if (hasFoldedRank()) {
            String pattern = "%" + escapeLike(compact) + "%";
            for (int column = 0; column < columnCount; column++) statement.setString(index++, pattern);
        }
        return index;
    }

    public void bindRank(PreparedStatement statement, int index, int columnCount) throws SQLException {
        List<String> ranks = hasFoldedRank()
                ? List.of(text, compact, escapeLike(text) + "%", escapeLike(compact) + "%")
                : List.of(text, escapeLike(text) + "%");
        for (String rank : ranks) {
            for (int column = 0; column < columnCount; column++) statement.setString(index++, rank);
        }
    }

    private boolean hasFoldedRank() {
        return !compact.isEmpty() && !compact.equals(text);
    }

    private static String rankGroup(String[] columns, boolean folded, String operator) {
        return Arrays.stream(columns).map(column -> {
            String key = "lower(" + column + ")";
            if (folded) {
                for (String separator : List.of(" ", "_", "-", ".", "/", ":")) {
                    key = "replace(" + key + ",'" + separator + "','')";
                }
            }
            return key + operator;
        }).collect(Collectors.joining(" or "));
    }

    private static String escapeLike(String token) {
        return token.replace("!", "!!").replace("%", "!%").replace("_", "!_");
    }
}
