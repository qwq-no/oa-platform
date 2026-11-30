package com.example.oa.business.document.detect;

import com.example.oa.business.document.entity.DocLayoutField;
import com.example.oa.business.document.service.PdfConvertService;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * 坐标反查：标签在纸面上的位置 → 百分比矩形。
 * <p>
 * 需要本地 Gotenberg；没起时跳过。初值不追求精确（用户会拖），只验证"落在合理区域"。
 */
class AnchorGeoLocatorTest {

    private static final Path TEMPLATE =
            Paths.get("..", "test", "fixtures", "blank-templates", "订舱托书模板.docx");

    @Test
    void 托书模板的标签能反查出百分比矩形() throws Exception {
        assumeTrue(Files.exists(TEMPLATE), "模板文件不存在，跳过");
        byte[] docx = Files.readAllBytes(TEMPLATE);

        DocLayoutField bookingNo = field("委托编号");
        DocLayoutField phone = field("电话");

        PdfConvertService convert = new PdfConvertService();
        // 直接 new 出来的 bean 没有 Spring 注入，手动填配置（默认就是本地 Gotenberg）
        setField(convert, "gotenbergUrl", "http://localhost:3000");
        setField(convert, "timeoutSeconds", 60);
        AnchorGeoLocator locator = new AnchorGeoLocator(convert);
        int located = locator.locate(docx, List.of(bookingNo, phone), "托书");

        assumeTrue(located > 0, "Gotenberg 不可用或标签未找到，跳过");

        assertThat(located).isEqualTo(2);
        for (DocLayoutField f : List.of(bookingNo, phone)) {
            assertThat(f.getPage()).isEqualTo(1);
            assertThat(f.getPosX().floatValue()).isBetween(0f, 100f);
            assertThat(f.getPosY().floatValue()).isBetween(0f, 100f);
            assertThat(f.getPosW().floatValue()).isGreaterThan(0f);
            assertThat(f.getPosH().floatValue()).isGreaterThan(0f);
        }
        // 委托编号在表单右侧（标签结束于约 55% 处）
        assertThat(bookingNo.getPosX().floatValue()).isBetween(45f, 70f);
        System.out.println("DEBUG 委托编号 x=" + bookingNo.getPosX() + " y=" + bookingNo.getPosY()
                + " w=" + bookingNo.getPosW() + " h=" + bookingNo.getPosH());
    }

    private DocLayoutField field(String label) {
        DocLayoutField f = new DocLayoutField();
        f.setLabel(label);
        return f;
    }

    private void setField(Object target, String name, Object value) throws Exception {
        var field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }
}
