package com.example.oa.business.semantic.support;

import com.example.oa.business.semantic.dto.SemanticQueryRequest;
import com.example.oa.business.semantic.entity.SemanticEntity;
import com.example.oa.business.semantic.entity.SemanticRelation;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 把 {@code POST /semantic/query} 编成一条参数化 SQL。
 * <p>
 * 安全边界（这是本批最要紧的地方）：
 * <ul>
 *   <li>表名、列名只来自 {@code semantic_entity}，且再校验一次标识符字符集；</li>
 *   <li>{@code sql_fragment} 只允许占位符 + 标识符 + {@code = , ( )}，出现引号/分号/注释符直接拒绝；</li>
 *   <li>所有值走 {@code ?}，过滤器只有 9 个运算符白名单。</li>
 * </ul>
 * 关系形态：
 * <ul>
 *   <li>{@code fk}：{@code JOIN t ON <fragment>}；</li>
 *   <li>{@code join_table}：片段是 EXISTS 子查询谓词，中间表不占别名；</li>
 *   <li>{@code recursive}：{@code WITH RECURSIVE hopN} 从整表出发、按 origin 回连（构建期拿不到行 id），
 *       在 17 个部门的量级下这个代价可忽略；数据量大了要改成先查 id 再递归。</li>
 * </ul>
 */
public final class SemanticSqlBuilder {

    public static final int MAX_HOPS = 3;
    public static final int MAX_ROWS = 200;
    public static final int MAX_DEPTH = 5;

    private static final Set<String> OPS =
            Set.of("eq", "ne", "gt", "gte", "lt", "lte", "in", "not_in", "contains");

    private static final Set<String> PLACEHOLDERS =
            Set.of("from_table", "to_table", "from_col", "to_col", "from_pk", "to_pk");

    private static final Pattern PLACEHOLDER = Pattern.compile("\\{([a-z_]+)}");
    private static final Pattern IDENT = Pattern.compile("^[A-Za-z_][A-Za-z0-9_]*$");
    /** 片段去掉占位符后只允许这些字符。 */
    private static final Pattern FRAGMENT_BODY = Pattern.compile("^[A-Za-z0-9_.=\\s(),]*$");

    private SemanticSqlBuilder() {
    }

    /** 一列输出：对外键 = 实体前缀 + 列名（同一实体出现两次时前缀带序号）。 */
    public record Column(String key, String alias, String column, String entityKey, String field) {
    }

    public record Built(String sql, List<Object> params, List<String> path, List<Column> columns) {
    }

    public static Built build(SemanticQueryRequest request,
                              Map<String, SemanticEntity> entities,
                              Map<String, SemanticRelation> relations) {
        if (request == null || request.getEntity() == null || request.getEntity().isBlank()) {
            throw new SemanticRequestException("entity 不能为空");
        }
        SemanticEntity start = entities.get(request.getEntity());
        if (start == null) {
            throw new SemanticRequestException("未知实体：" + request.getEntity()
                    + "（可用：" + String.join(", ", new TreeSet<>(entities.keySet())) + "）");
        }
        validateEntity(start);

        List<SemanticQueryRequest.Traverse> traverse =
                request.getTraverse() == null ? List.of() : request.getTraverse();
        if (traverse.size() > MAX_HOPS) {
            throw new SemanticRequestException("最多 " + MAX_HOPS + " 跳，收到 " + traverse.size());
        }

        List<Object> cteParams = new ArrayList<>();
        List<Object> joinParams = new ArrayList<>();
        List<Object> filterParams = new ArrayList<>();
        StringBuilder cte = new StringBuilder();
        StringBuilder joins = new StringBuilder();
        StringBuilder where = new StringBuilder();
        StringBuilder select = new StringBuilder();
        List<String> path = new ArrayList<>();
        List<Column> columns = new ArrayList<>();
        Map<String, Integer> prefixCount = new LinkedHashMap<>();

        SemanticEntity current = start;
        String currentAlias = "e0";
        addColumns(select, columns, start, currentAlias, prefixCount);

        if (request.getFilters() != null) {
            for (SemanticQueryRequest.Filter filter : request.getFilters()) {
                appendFilter(where, filterParams, currentAlias, start, filter);
            }
        }

        for (int i = 0; i < traverse.size(); i++) {
            SemanticQueryRequest.Traverse step = traverse.get(i);
            SemanticRelation relation = relations.get(step.getRelation());
            if (relation == null) {
                throw new SemanticRequestException("未知关系：" + step.getRelation());
            }
            if (!relation.getFromEntity().equals(current.getEntityKey())) {
                throw new SemanticRequestException("关系 " + relation.getRelationKey() + " 的起点是 "
                        + relation.getFromEntity() + "，而当前实体是 " + current.getEntityKey());
            }
            SemanticEntity target = entities.get(relation.getToEntity());
            if (target == null) {
                throw new SemanticRequestException("关系 " + relation.getRelationKey()
                        + " 指向未登记的实体：" + relation.getToEntity());
            }
            validateEntity(target);
            String alias = "e" + (i + 1);

            switch (relation.getKind() == null ? "" : relation.getKind()) {
                case "fk" -> joins.append(" JOIN ").append(target.getTableName()).append(' ').append(alias)
                        .append(" ON ").append(resolve(relation, currentAlias, alias,
                                current.getPkColumn(), target.getPkColumn()));
                case "join_table" -> joins.append(" JOIN ").append(target.getTableName()).append(' ').append(alias)
                        .append(" ON ").append(resolve(relation, currentAlias, alias,
                                current.getPkColumn(), target.getPkColumn()));
                case "recursive" -> appendRecursive(cte, joins, cteParams, joinParams,
                        relation, current, target, currentAlias, alias, i, step.getDepth());
                default -> throw new SemanticRequestException("不支持的关系形态：" + relation.getKind());
            }
            addColumns(select, columns, target, alias, prefixCount);
            path.add(current.getEntityKey() + " → " + target.getEntityKey()
                    + "（" + relation.getLabelZh() + "）");
            current = target;
            currentAlias = alias;
        }

        StringBuilder sql = new StringBuilder();
        if (cte.length() > 0) {
            sql.append(cte).append(' ');
        }
        sql.append("SELECT ").append(select)
                .append(" FROM ").append(start.getTableName()).append(" e0")
                .append(joins);
        if (where.length() > 0) {
            sql.append(" WHERE ").append(where);
        }
        sql.append(" LIMIT ").append(limitOf(request) + 1);

        List<Object> params = new ArrayList<>();
        params.addAll(cteParams);
        params.addAll(joinParams);
        params.addAll(filterParams);
        return new Built(sql.toString(), params, path, columns);
    }

    /** 白名单校验：实体表名/主键/列名都必须是合法标识符。 */
    public static void validateEntity(SemanticEntity entity) {
        if (entity.getEnabled() != null && entity.getEnabled() == 0) {
            throw new SemanticRequestException("实体未启用：" + entity.getEntityKey());
        }
        requireIdent(entity.getTableName(), "表名");
        requireIdent(entity.getPkColumn(), "主键列");
        for (String column : splitColumns(entity.getSearchableColumns())) {
            requireIdent(column, "列名");
        }
    }

    /** 片段校验：占位符在白名单内，其余字符只能是标识符/等号/逗号/括号/空白。 */
    public static void validateFragment(String fragment) {
        if (fragment == null || fragment.isBlank()) {
            throw new IllegalStateException("关系的 sql_fragment 为空");
        }
        Matcher m = PLACEHOLDER.matcher(fragment);
        StringBuilder body = new StringBuilder();
        int last = 0;
        while (m.find()) {
            if (!PLACEHOLDERS.contains(m.group(1))) {
                throw new IllegalStateException("片段出现未允许的占位符：{" + m.group(1) + "}");
            }
            body.append(fragment, last, m.start());
            last = m.end();
        }
        body.append(fragment.substring(last));
        if (!FRAGMENT_BODY.matcher(body.toString()).matches()) {
            throw new IllegalStateException("片段含可疑字符：" + fragment);
        }
    }

    public static List<String> splitColumns(String columns) {
        if (columns == null || columns.isBlank()) {
            return List.of();
        }
        return Arrays.stream(columns.split(",")).map(String::trim).filter(s -> !s.isEmpty()).toList();
    }

    private static void appendRecursive(StringBuilder cte, StringBuilder joins, List<Object> cteParams,
                                        List<Object> joinParams, SemanticRelation relation,
                                        SemanticEntity from, SemanticEntity to,
                                        String fromAlias, String toAlias, int hopIndex, Integer depth) {
        int levels = depth == null ? 1 : depth;
        if (levels < 1 || levels > MAX_DEPTH) {
            throw new SemanticRequestException("recursive 的 depth 必须在 1–" + MAX_DEPTH + " 之间");
        }
        if (!from.getTableName().equals(to.getTableName())) {
            throw new IllegalStateException("recursive 关系只支持自引用实体：" + relation.getRelationKey());
        }
        if (relation.getFromCol() == null || relation.getToCol() == null) {
            throw new IllegalStateException("recursive 关系缺 from_col/to_col：" + relation.getRelationKey());
        }
        String cteName = "hop" + hopIndex;
        if (cte.length() > 0) {
            cte.append(", ");
        } else {
            cte.append("WITH RECURSIVE ");
        }
        cte.append(cteName).append(" AS (")
                .append("SELECT t.").append(relation.getToCol()).append(" AS origin_id, t.")
                .append(relation.getToCol()).append(" AS cur_id, t.").append(relation.getFromCol())
                .append(" AS ").append(relation.getFromCol()).append(", 0 AS depth FROM ")
                .append(from.getTableName()).append(" t")
                .append(" UNION ALL ")
                .append("SELECT h.origin_id, p.").append(relation.getToCol()).append(" AS cur_id, p.")
                .append(relation.getFromCol()).append(" AS ").append(relation.getFromCol())
                .append(", h.depth + 1 FROM ").append(cteName).append(" h JOIN ")
                .append(to.getTableName()).append(" p ON ")
                .append(resolve(relation, "h", "p", from.getPkColumn(), to.getPkColumn()))
                .append(" WHERE h.depth < ?)");
        cteParams.add(levels);
        joins.append(" JOIN ").append(cteName).append(" ON ").append(cteName).append(".origin_id = ")
                .append(fromAlias).append('.').append(from.getPkColumn())
                .append(" AND ").append(cteName).append(".depth = ?")
                .append(" JOIN ").append(to.getTableName()).append(' ').append(toAlias)
                .append(" ON ").append(toAlias).append('.').append(to.getPkColumn())
                .append(" = ").append(cteName).append(".cur_id");
        joinParams.add(levels);
    }

    private static void appendFilter(StringBuilder where, List<Object> params,
                                     String alias, SemanticEntity entity,
                                     SemanticQueryRequest.Filter filter) {
        if (filter == null || filter.getField() == null) {
            throw new SemanticRequestException("filter 缺 field");
        }
        List<String> allowed = splitColumns(entity.getSearchableColumns());
        if (!allowed.contains(filter.getField())) {
            throw new SemanticRequestException("字段不在白名单：" + filter.getField()
                    + "（" + entity.getEntityKey() + " 可用：" + String.join(", ", allowed) + "）");
        }
        String op = filter.getOp() == null ? "eq" : filter.getOp();
        if (!OPS.contains(op)) {
            throw new SemanticRequestException("不支持的过滤运算符：" + op);
        }
        String column = alias + "." + filter.getField();
        Object value = filter.getValue();
        if (where.length() > 0) {
            where.append(" AND ");
        }
        switch (op) {
            case "contains" -> {
                where.append(column).append(" LIKE ?");
                params.add("%" + value + "%");
            }
            case "in", "not_in" -> {
                if (!(value instanceof Collection<?> values) || values.isEmpty()) {
                    throw new SemanticRequestException(op + " 的 value 必须是非空数组");
                }
                where.append(column).append("in".equals(op) ? " IN (" : " NOT IN (");
                int i = 0;
                for (Object v : values) {
                    if (i++ > 0) {
                        where.append(", ");
                    }
                    where.append('?');
                    params.add(v);
                }
                where.append(")");
            }
            default -> {
                where.append(column).append(' ').append(sqlOp(op)).append(" ?");
                params.add(value);
            }
        }
    }

    private static String sqlOp(String op) {
        return switch (op) {
            case "eq" -> "=";
            case "ne" -> "<>";
            case "gt" -> ">";
            case "gte" -> ">=";
            case "lt" -> "<";
            case "lte" -> "<=";
            default -> throw new SemanticRequestException("不支持的过滤运算符：" + op);
        };
    }

    private static String resolve(SemanticRelation relation, String fromTable, String toTable,
                                  String fromPk, String toPk) {
        String fragment = relation.getSqlFragment();
        validateFragment(fragment);
        // 按需取值：join_table 的片段不引用 {from_col}，就不该因为它为空而报错
        Map<String, String> values = new LinkedHashMap<>();
        values.put("from_table", fromTable);
        values.put("to_table", toTable);
        values.put("from_col", relation.getFromCol());
        values.put("to_col", relation.getToCol());
        values.put("from_pk", fromPk);
        values.put("to_pk", toPk);

        Matcher m = PLACEHOLDER.matcher(fragment);
        StringBuilder sb = new StringBuilder();
        int last = 0;
        while (m.find()) {
            sb.append(fragment, last, m.start());
            sb.append(need(values.get(m.group(1)), relation, m.group(1)));
            last = m.end();
        }
        sb.append(fragment.substring(last));
        return sb.toString();
    }

    private static String need(String value, SemanticRelation relation, String placeholder) {
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("关系 " + relation.getRelationKey()
                    + " 缺少占位符 {" + placeholder + "} 所需的值");
        }
        return value;
    }

    private static void addColumns(StringBuilder select, List<Column> columns, SemanticEntity entity,
                                   String alias, Map<String, Integer> prefixCount) {
        int seen = prefixCount.getOrDefault(entity.getEntityKey(), 0) + 1;
        prefixCount.put(entity.getEntityKey(), seen);
        String prefix = seen == 1 ? entity.getEntityKey() : entity.getEntityKey() + seen;
        for (String column : splitColumns(entity.getSearchableColumns())) {
            if (select.length() > 0) {
                select.append(", ");
            }
            String key = prefix + "." + column;
            select.append(alias).append('.').append(column).append(" AS `").append(key).append('`');
            columns.add(new Column(key, alias, column, entity.getEntityKey(), column));
        }
    }

    private static int limitOf(SemanticQueryRequest request) {
        Integer limit = request.getLimit();
        if (limit == null || limit <= 0 || limit > MAX_ROWS) {
            return MAX_ROWS;
        }
        return limit;
    }

    private static void requireIdent(String value, String what) {
        if (value == null || !IDENT.matcher(value).matches()) {
            throw new IllegalStateException(what + "不是合法标识符：" + value);
        }
    }
}
