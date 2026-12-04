package com.example.oa.business.document.service;

import com.example.oa.business.document.entity.DocFile;
import com.example.oa.business.document.support.PdfPages;
import com.example.oa.common.exception.BusinessException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.springframework.stereotype.Service;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 文档页面预览：把 PDF 的第 N 页渲成 PNG，供前端"点一下就定位"。
 * <p>
 * docx 先经 Gotenberg 转 PDF 再渲；结果按文件摘要缓存在内存里（同一文件只渲一次）。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PreviewService {

    private static final int DPI = 110;
    private static final int MAX_CACHE = 64;

    private final FileStorageService fileStorageService;
    private final PdfConvertService pdfConvertService;

    /** key: sha256#page */
    private final Map<String, byte[]> cache = new ConcurrentHashMap<>();

    public byte[] png(DocFile file, int page) {
        if (page < 1) {
            throw new BusinessException("页码从 1 开始");
        }
        String key = file.getSha256() + "#" + page;
        byte[] cached = cache.get(key);
        if (cached != null) {
            return cached;
        }
        try {
            byte[] pdf = readAsPdf(file);
            byte[] png = render(pdf, page);
            if (cache.size() > MAX_CACHE) {
                cache.clear();
            }
            cache.put(key, png);
            return png;
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            log.warn("预览渲染失败: {}", e.getMessage());
            throw new BusinessException("预览渲染失败: " + e.getMessage());
        }
    }

    /** 文档页数：预览与盖章共用同一份实现（docx 先转 PDF 再数） */
    public int pageCount(DocFile file) {
        try {
            return PdfPages.count(readAsPdf(file));
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            throw new BusinessException("读取 PDF 页数失败: " + e.getMessage());
        }
    }

    private byte[] readAsPdf(DocFile file) throws Exception {
        byte[] content = Files.readAllBytes(fileStorageService.pathOf(file));
        boolean isPdf = "application/pdf".equalsIgnoreCase(file.getMime())
                || file.getFileName().toLowerCase().endsWith(".pdf");
        if (isPdf) {
            return content;
        }
        // docx 模板：先转 PDF
        return pdfConvertService.docxToPdf(content, file.getFileName());
    }

    private byte[] render(byte[] pdf, int page) throws Exception {
        try (PDDocument doc = Loader.loadPDF(pdf);
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            if (page > doc.getNumberOfPages()) {
                throw new BusinessException("页码越界，文档共 " + doc.getNumberOfPages() + " 页");
            }
            BufferedImage image = new PDFRenderer(doc).renderImageWithDPI(page - 1, DPI);
            ImageIO.write(image, "png", out);
            return out.toByteArray();
        }
    }

}

