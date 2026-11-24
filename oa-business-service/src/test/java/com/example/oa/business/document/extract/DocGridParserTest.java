package com.example.oa.business.document.extract;

import com.example.oa.business.document.extract.model.GridCell;
import com.example.oa.business.document.extract.model.GridTable;
import com.example.oa.business.document.extract.model.TableDirection;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class DocGridParserTest {

    private final DocGridParser parser = new DocGridParser();
    private final DirectionResolver directionResolver = new DirectionResolver();

    private List<GridTable> parse(String name) throws Exception {
        try (InputStream in = getClass().getResourceAsStream("/documents/" + name)) {
            assertThat(in).as("测试资源缺失: " + name).isNotNull();
            return parser.parse(in);
        }
    }

    @Test
    void 普通两列表应解析为12行2列且无合并() throws Exception {
        List<GridTable> tables = parse("sample-contract.docx");

        assertThat(tables).hasSize(1);
        GridTable table = tables.get(0);
        assertThat(table.getRowCount()).isEqualTo(12);
        assertThat(table.getColCount()).isEqualTo(2);
        assertThat(table.getCells()).hasSize(24);
        assertThat(table.getCells())
                .allMatch(c -> c.getSpan() == 1 && c.getRowSpan() == 1);
        assertThat(table.at(0, 0).getText()).isEqualTo("合同编号");
        assertThat(table.at(0, 1).getText()).isEqualTo("HT-2024-0912");
    }

    @Test
    void 合并单元格应归一为逻辑网格且不重复计数() throws Exception {
        List<GridTable> tables = parse("sample-merged.docx");

        assertThat(tables).hasSize(1);
        GridTable table = tables.get(0);

        // 横向合并：首行一个单元格占 3 列
        GridCell header = table.at(0, 0);
        assertThat(header).isNotNull();
        assertThat(header.getSpan()).isEqualTo(3);
        assertThat(header.getText()).isEqualTo("基本信息");
        assertThat(table.at(0, 1)).as("横向合并的覆盖位置不应再生成单元格").isNull();

        // 纵向合并：第 2 行首列续到第 3 行
        GridCell merged = table.at(2, 0);
        assertThat(merged).isNotNull();
        assertThat(merged.getRowSpan()).isEqualTo(2);
        assertThat(table.at(3, 0)).as("纵向合并的续行不应再生成单元格").isNull();

        // 逻辑坐标系：4 行 3 列；共 1+3+3+2 = 9 个逻辑单元格
        assertThat(table.getRowCount()).isEqualTo(4);
        assertThat(table.getColCount()).isEqualTo(3);
        assertThat(table.getCells()).hasSize(9);
        assertThat(table.covering(3, 0).getText()).isEqualTo("收货信息");
    }

    @Test
    void 每张表独立判定方向_两列标签值表判为横向() throws Exception {
        List<GridTable> tables = parse("sample-contract.docx");
        directionResolver.resolveAll(tables, Set.of());

        int[] score = directionResolver.score(tables.get(0), Set.of());
        assertThat(score[0]).as("横向可取值数").isGreaterThan(0);

        assertThat(tables.get(0).getDirection()).isEqualTo(TableDirection.HORIZONTAL);
    }

    @Test
    void 合并表方向判定不抛错且给出确定结果() throws Exception {
        List<GridTable> tables = parse("sample-merged.docx");
        directionResolver.resolveAll(tables, Set.of("合同编号", "收货人", "联系电话"));

        assertThat(tables.get(0).getDirection()).isNotNull();
        // 该表的值都在标签右侧，应判横向
        assertThat(tables.get(0).getDirection()).isEqualTo(TableDirection.HORIZONTAL);
    }
}
