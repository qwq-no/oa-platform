package com.example.oa.business.semantic.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** B69 批量姓名：去重、空集合不发查询、部门名同口径。 */
class PeopleDirectoryTest {

    private JdbcTemplate jdbcTemplate;
    private PeopleDirectory directory;

    @BeforeEach
    void setUp() {
        jdbcTemplate = mock(JdbcTemplate.class);
        directory = new PeopleDirectory(jdbcTemplate);
    }

    @Test
    void employeeNames_dedupes_and_filters_blank() {
        when(jdbcTemplate.queryForList(anyString(), any(Object[].class))).thenReturn(List.of(
                Map.of("id", "e1", "real_name", "王子涵"),
                Map.of("id", "e2", "real_name", "孙丽华")));

        Map<String, String> names = directory.employeeNames(Arrays.asList("e1", "e1", null, " ", "e2"));

        assertEquals(2, names.size());
        assertEquals("王子涵", names.get("e1"));
        assertEquals("孙丽华", names.get("e2"));

        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<Object[]> args = ArgumentCaptor.forClass(Object[].class);
        verify(jdbcTemplate).queryForList(sql.capture(), args.capture());
        assertTrue(sql.getValue().contains("FROM sys_employee WHERE id IN (?,?)"), sql.getValue());
        assertArrayEquals(new Object[]{"e1", "e2"}, args.getValue(), "去重后只传 2 个 id");
    }

    @Test
    void empty_ids_send_no_query() {
        assertTrue(directory.employeeNames(List.of()).isEmpty());
        assertTrue(directory.employeeNames(null).isEmpty());
        assertTrue(directory.departmentNames(Arrays.asList(null, " ")).isEmpty());

        verify(jdbcTemplate, never()).queryForList(anyString(), any(Object[].class));
    }

    @Test
    void departmentNames_maps_id_to_name() {
        when(jdbcTemplate.queryForList(anyString(), any(Object[].class)))
                .thenReturn(List.of(Map.of("id", "d4", "name", "产品研发部")));

        Map<String, String> names = directory.departmentNames(List.of("d4", "d4"));

        assertEquals("产品研发部", names.get("d4"));
        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(jdbcTemplate).queryForList(sql.capture(), any(Object[].class));
        assertTrue(sql.getValue().contains("FROM sys_department WHERE id IN (?)"), sql.getValue());
    }
}
