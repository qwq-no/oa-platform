package com.example.oa.business.semantic.support;

import com.example.oa.business.semantic.dto.SemanticQueryRequest;
import com.example.oa.business.semantic.entity.SemanticEntity;
import com.example.oa.business.semantic.entity.SemanticRelation;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * SQL 构建与白名单：这是本批的安全边界，重点钉"拒绝"而不是"能查"。
 */
class SemanticSqlBuilderTest {

    private static final Map<String, String> LABELS = Map.of(
            "employee_in_department", "员工所属部门",
            "department_manager", "部门负责人",
            "department_ancestor", "上级部门（可多级）",
            "employee_superior", "直属上级");

    @Test
    void 未知实体直接拒绝并列出可用实体() {
        SemanticQueryRequest request = new SemanticQueryRequest();
        request.setEntity("sys_user");
        SemanticRequestException e = assertThrows(SemanticRequestException.class,
                () -> SemanticSqlBuilder.build(request, entities(), relations()));
        assertTrue(e.getMessage().contains("未知实体"));
        assertTrue(e.getMessage().contains("employee"));
    }

    @Test
    void 非白名单字段直接拒绝() {
        SemanticQueryRequest request = new SemanticQueryRequest();
        request.setEntity("employee");
        SemanticQueryRequest.Filter filter = new SemanticQueryRequest.Filter();
        filter.setField("password");
        filter.setOp("eq");
        filter.setValue("x");
        request.setFilters(List.of(filter));

        assertThrows(SemanticRequestException.class,
                () -> SemanticSqlBuilder.build(request, entities(), relations()));
    }

    @Test
    void 超过三跳直接拒绝() {
        SemanticQueryRequest request = new SemanticQueryRequest();
        request.setEntity("employee");
        request.setTraverse(List.of(step("employee_in_department"), step("employee_in_department"),
                step("employee_in_department"), step("employee_in_department")));
        assertThrows(SemanticRequestException.class,
                () -> SemanticSqlBuilder.build(request, entities(), relations()));
    }

    @Test
    void 外键关系拼成参数化JOIN() {
        SemanticQueryRequest request = new SemanticQueryRequest();
        request.setEntity("employee");
        SemanticQueryRequest.Filter filter = new SemanticQueryRequest.Filter();
        filter.setField("real_name");
        filter.setOp("eq");
        filter.setValue("吴佳慧");
        request.setFilters(List.of(filter));
        request.setTraverse(List.of(step("employee_in_department")));

        SemanticSqlBuilder.Built built = SemanticSqlBuilder.build(request, entities(), relations());

        assertTrue(built.sql().contains("FROM sys_employee e0 JOIN sys_department e1 ON e1.id = e0.department_id"));
        assertTrue(built.sql().contains("WHERE e0.real_name = ?"));
        assertTrue(built.sql().endsWith("LIMIT 201"));
        assertEquals(List.of("吴佳慧"), built.params());
        assertEquals(List.of("employee → department（员工所属部门）"), built.path());
        assertTrue(built.columns().stream().anyMatch(c -> c.key().equals("department.name")));
    }

    @Test
    void 递归关系生成WITHRECURSIVE并按depth参数化() {
        SemanticQueryRequest request = new SemanticQueryRequest();
        request.setEntity("department");
        SemanticQueryRequest.Traverse traverse = new SemanticQueryRequest.Traverse();
        traverse.setRelation("department_ancestor");
        traverse.setDepth(2);
        request.setTraverse(List.of(traverse));

        SemanticSqlBuilder.Built built = SemanticSqlBuilder.build(request, entities(), relations());

        assertTrue(built.sql().startsWith("WITH RECURSIVE hop0 AS"));
        assertTrue(built.sql().contains("p.id = h.parent_id"));
        assertTrue(built.sql().contains("JOIN hop0 ON hop0.origin_id = e0.id AND hop0.depth = ?"));
        assertTrue(built.sql().contains("JOIN sys_department e1 ON e1.id = hop0.cur_id"));
        assertEquals(List.of(2, 2), built.params());
    }

    @Test
    void 中间表关系用EXISTS且前缀带序号() {
        SemanticQueryRequest request = new SemanticQueryRequest();
        request.setEntity("employee");
        request.setTraverse(List.of(step("employee_superior")));

        SemanticSqlBuilder.Built built = SemanticSqlBuilder.build(request, entities(), relations());

        assertTrue(built.sql().contains("EXISTS (SELECT 1 FROM employee_report_relation rel"));
        assertTrue(built.columns().stream().anyMatch(c -> c.key().equals("employee2.real_name")));
    }

    @Test
    void 片段里的分号与未知占位符被拒绝() {
        assertThrows(IllegalStateException.class,
                () -> SemanticSqlBuilder.validateFragment("{to_table}.id = {from_table}.id; DROP TABLE x"));
        assertThrows(IllegalStateException.class,
                () -> SemanticSqlBuilder.validateFragment("{evil}.id = {from_table}.id"));
        assertThrows(IllegalStateException.class,
                () -> SemanticSqlBuilder.validateFragment("{to_table}.id = '{from_table}'.id"));
    }

    private static SemanticQueryRequest.Traverse step(String relation) {
        SemanticQueryRequest.Traverse traverse = new SemanticQueryRequest.Traverse();
        traverse.setRelation(relation);
        return traverse;
    }

    private static Map<String, SemanticEntity> entities() {
        Map<String, SemanticEntity> map = new LinkedHashMap<>();
        map.put("employee", entity("employee", "sys_employee", "id,real_name,employee_no,department_id,position,status"));
        map.put("department", entity("department", "sys_department", "id,name,parent_id,manager_id,status"));
        return map;
    }

    private static Map<String, SemanticRelation> relations() {
        Map<String, SemanticRelation> map = new LinkedHashMap<>();
        map.put("employee_in_department", relation("employee_in_department", "employee", "department",
                "fk", "department_id", "id", "{to_table}.{to_col} = {from_table}.{from_col}"));
        map.put("department_manager", relation("department_manager", "department", "employee",
                "fk", "manager_id", "id", "{to_table}.{to_col} = {from_table}.{from_col}"));
        map.put("department_ancestor", relation("department_ancestor", "department", "department",
                "recursive", "parent_id", "id", "{to_table}.{to_col} = {from_table}.{from_col}"));
        map.put("employee_superior", relation("employee_superior", "employee", "employee",
                "join_table", null, null,
                "EXISTS (SELECT 1 FROM employee_report_relation rel "
                        + "WHERE rel.subordinate_id = {from_table}.{from_pk} "
                        + "AND rel.superior_id = {to_table}.{to_pk})"));
        return map;
    }

    private static SemanticEntity entity(String key, String table, String columns) {
        SemanticEntity entity = new SemanticEntity();
        entity.setEntityKey(key);
        entity.setTableName(table);
        entity.setPkColumn("id");
        entity.setLabelZh(key);
        entity.setSearchableColumns(columns);
        entity.setEnabled(1);
        return entity;
    }

    private static SemanticRelation relation(String key, String from, String to, String kind,
                                             String fromCol, String toCol, String fragment) {
        SemanticRelation relation = new SemanticRelation();
        relation.setRelationKey(key);
        relation.setFromEntity(from);
        relation.setToEntity(to);
        relation.setKind(kind);
        relation.setFromCol(fromCol);
        relation.setToCol(toCol);
        relation.setSqlFragment(fragment);
        relation.setLabelZh(LABELS.getOrDefault(key, key));
        relation.setEnabled(1);
        return relation;
    }
}
