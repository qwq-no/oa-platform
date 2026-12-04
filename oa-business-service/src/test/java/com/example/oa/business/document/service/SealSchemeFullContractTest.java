package com.example.oa.business.document.service;

import com.example.oa.business.document.entity.DocSealScheme;
import com.example.oa.business.document.entity.DocSealSchemeItem;
import com.example.oa.business.document.mapper.DocSealSchemeItemMapper;
import com.example.oa.business.document.mapper.DocSealSchemeMapper;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/**
 * 真实响应（{@code list()} 的输出，含 {@code sortNo}/{@code id}/{@code schemeId}）与完整快照逐键一致。
 * <p>
 * 07 的 {@code seal-scheme.json} 盯的是"最小形态"（删掉 sortNo 也不会红）；
 * 本测试盯"真实形态"：顶层 5 键、条目 10 键，多一个少一个都红。
 * 比较器与 07 共用 {@link ContractJson}，没有第二套。
 */
class SealSchemeFullContractTest {

    private static final Path SNAPSHOT = Path.of("src/test/resources/contract/seal-scheme-full.json");

    private final ObjectMapper mapper = new ObjectMapper()
            .setSerializationInclusion(JsonInclude.Include.NON_NULL)
            .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS);

    private DocSealSchemeMapper schemeMapper;
    private DocSealSchemeItemMapper itemMapper;
    private SealSchemeService service;

    @BeforeEach
    void setUp() {
        schemeMapper = Mockito.mock(DocSealSchemeMapper.class);
        itemMapper = Mockito.mock(DocSealSchemeItemMapper.class);
        service = new SealSchemeService(schemeMapper, itemMapper,
                Mockito.mock(TemplateService.class), Mockito.mock(SealService.class),
                Mockito.mock(StampService.class), Mockito.mock(FileStorageService.class),
                Mockito.mock(DocumentAccessGuard.class));
    }

    /** 与快照同值的真实形态：一条方案（id=7, sortNo=2）+ 两条条目（一普通一骑缝） */
    private JsonNode realResponse() throws Exception {
        DocSealScheme scheme = new DocSealScheme();
        scheme.setId(7L);
        scheme.setTemplateId(12L);
        scheme.setName("双章·声明+骑缝");
        scheme.setSortNo(2);
        when(schemeMapper.selectList(any())).thenReturn(List.of(scheme));

        // 条目 22 故意是"存量行"：diameterPct 为 null，靠 view() 补成 20.000；ridgeSide 直接给 RIGHT
        DocSealSchemeItem normal = item(21L, "70.480", "79.120", new BigDecimal("20.000"), "NONE");
        DocSealSchemeItem ridge = item(22L, "44.000", "60.000", null, "RIGHT");
        when(itemMapper.selectList(any())).thenReturn(List.of(normal, ridge));

        List<Map<String, Object>> result = service.list(12L);
        assertThat(result).hasSize(1);
        return mapper.valueToTree(result.get(0));
    }

    private DocSealSchemeItem item(long id, String xPct, String yPct, BigDecimal diameterPct, String ridgeSide) {
        DocSealSchemeItem it = new DocSealSchemeItem();
        it.setId(id);
        it.setSchemeId(7L);
        it.setSealId(1L);
        it.setPage(1);
        it.setPosX(new BigDecimal(xPct));
        it.setPosY(new BigDecimal(yPct));
        it.setDiameterPct(diameterPct);
        it.setDiameterMm(new BigDecimal("42.0"));
        it.setOpacity(new BigDecimal("0.9"));
        it.setRidgeSide(ridgeSide);
        return it;
    }

    @Test
    void 真实响应与完整快照逐键一致() throws Exception {
        JsonNode expected = mapper.readTree(Files.readString(SNAPSHOT));
        ContractJson.assertSnapshot(expected, realResponse());
    }

    @Test
    void 顶层5个键_条目10个键_一个不多一个不少() throws Exception {
        JsonNode actual = realResponse();

        assertThat(ContractJson.keys(actual))
                .containsExactly("id", "items", "name", "sortNo", "templateId");
        for (JsonNode item : actual.get("items")) {
            assertThat(ContractJson.keys(item)).containsExactly(
                    "diameterMm", "diameterPct", "id", "opacity", "page",
                    "ridgeSide", "schemeId", "sealId", "xPct", "yPct");
        }
    }

    @Test
    void 存量条目直径百分比为null时响应里已被补成20() {
        DocSealScheme scheme = new DocSealScheme();
        scheme.setId(7L);
        scheme.setTemplateId(12L);
        scheme.setName("双章·声明+骑缝");
        scheme.setSortNo(2);
        when(schemeMapper.selectList(any())).thenReturn(List.of(scheme));
        // 存量行：早期前端没传 diameterPct，ridge 列也是后来才加的（null）
        when(itemMapper.selectList(any())).thenReturn(List.of(item(23L, "10", "40", null, null)));

        JsonNode item = mapper.valueToTree(service.list(12L).get(0)).get("items").get(0);

        assertThat(item.get("diameterPct").isNull()).isFalse();
        assertThat(ContractJson.normalize(item.get("diameterPct"))).isEqualTo("20");
        assertThat(ContractJson.normalize(item.get("ridgeSide"))).isEqualTo("NONE");
    }

    @Test
    void 键名必须是xPct而不是Lombok推断的xpct() throws Exception {
        String json = mapper.writeValueAsString(realResponse());

        assertThat(json).contains("\"xPct\"").contains("\"yPct\"");
        assertThat(json).doesNotContain("\"xpct\"").doesNotContain("\"ypct\"");
    }
}
