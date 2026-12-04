package com.example.oa.business.document.service;

import com.example.oa.business.document.entity.DocFile;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mockito;

import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

/**
 * `GET /document/files/{id}/page-count` 的底层：页数复用同一份 {@code PdfPages}。
 */
class PreviewServicePageCountTest {

    @TempDir
    Path tmp;

    private FileStorageService fileStorageService;
    private PdfConvertService pdfConvertService;
    private PreviewService service;

    @BeforeEach
    void setUp() {
        fileStorageService = Mockito.mock(FileStorageService.class);
        pdfConvertService = Mockito.mock(PdfConvertService.class);
        service = new PreviewService(fileStorageService, pdfConvertService);
    }

    private byte[] pdf(int pages) throws Exception {
        try (PDDocument doc = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            for (int i = 0; i < pages; i++) {
                doc.addPage(new PDPage(PDRectangle.A4));
            }
            doc.save(out);
            return out.toByteArray();
        }
    }

    private DocFile file(String name, String mime, Path path) {
        DocFile file = new DocFile();
        file.setId(1L);
        file.setFileName(name);
        file.setMime(mime);
        when(fileStorageService.pathOf(file)).thenReturn(path);
        return file;
    }

    @Test
    void PDF文件直接数页() throws Exception {
        Path path = tmp.resolve("three.pdf");
        Files.write(path, pdf(3));

        assertThat(service.pageCount(file("three.pdf", "application/pdf", path))).isEqualTo(3);
    }

    @Test
    void docx先转PDF再数页() throws Exception {
        Path path = tmp.resolve("two.docx");
        Files.write(path, new byte[]{1, 2, 3});
        when(pdfConvertService.docxToPdf(any(byte[].class), anyString())).thenReturn(pdf(2));

        assertThat(service.pageCount(file("two.docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document", path)))
                .isEqualTo(2);
    }
}
