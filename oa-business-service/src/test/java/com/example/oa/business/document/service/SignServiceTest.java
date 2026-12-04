package com.example.oa.business.document.service;

import com.example.oa.business.document.mapper.DocSignedMapper;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mockito;
import org.springframework.test.util.ReflectionTestUtils;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class SignServiceTest {

    @TempDir
    Path tempDir;

    private SignService signService;
    private StampService stampService;

    @BeforeEach
    void setUp() {
        CertService certService = new CertService();
        ReflectionTestUtils.setField(certService, "certPath", tempDir.resolve("signer.p12").toString());
        ReflectionTestUtils.setField(certService, "subject", "CN=Test Signer, O=OA, C=CN");
        signService = new SignService(certService, Mockito.mock(DocSignedMapper.class));
        stampService = new StampService();
    }

    @Test
    void 签名后可验签通过_签名者是本系统证书() {
        byte[] signed = signService.sign(emptyPdf(), "张三", "测试").pdf();

        SignService.VerifyResult result = signService.verify(signed);

        assertThat(result.valid()).isTrue();
        assertThat(result.signer()).isEqualTo("张三");
        assertThat(result.certFingerprint()).isNotBlank();
        assertThat(result.message()).contains("未被篡改");
    }

    @Test
    void 签名后改动文件_验签必须失败() throws Exception {
        byte[] signed = signService.sign(emptyPdf(), "张三", "测试").pdf();

        byte[] tampered;
        try (PDDocument doc = Loader.loadPDF(signed);
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            doc.getDocumentInformation().setTitle("被改过的标题");
            doc.save(out);
            tampered = out.toByteArray();
        }

        SignService.VerifyResult result = signService.verify(tampered);

        assertThat(result.valid()).isFalse();
    }

    @Test
    void 先盖章后签名_验签仍通过() throws Exception {
        // 新签名：page, xPct, yPct, widthMm, heightMm, diameterPct(兜底), opacity
        byte[] stamped = stampService.stamp(emptyPdf(), sealPng(), 1,
                new BigDecimal("60"), new BigDecimal("55"),
                new BigDecimal("42"), new BigDecimal("42"), null, new BigDecimal("0.9"));

        assertThat(stamped.length).isGreaterThan(500);

        SignService.VerifyResult result = signService.verify(signService.sign(stamped, "李四", "盖章后签名").pdf());
        assertThat(result.valid()).isTrue();
    }

    @Test
    void 未签名文件验签返回失败而不是抛异常() {
        SignService.VerifyResult result = signService.verify(emptyPdf());

        assertThat(result.valid()).isFalse();
        assertThat(result.message()).contains("未签名");
    }

    private byte[] emptyPdf() {
        try (PDDocument doc = new PDDocument();
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            doc.addPage(new PDPage(PDRectangle.A4));
            doc.save(out);
            return out.toByteArray();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private byte[] sealPng() throws Exception {
        BufferedImage image = new BufferedImage(120, 120, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = image.createGraphics();
        g.setColor(new Color(200, 30, 30, 220));
        g.fillOval(10, 10, 100, 100);
        g.dispose();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, "png", out);
        return new ByteArrayInputStream(out.toByteArray()).readAllBytes();
    }
}
