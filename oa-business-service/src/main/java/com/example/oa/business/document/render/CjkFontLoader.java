package com.example.oa.business.document.render;

import com.example.oa.common.exception.BusinessException;
import lombok.extern.slf4j.Slf4j;
import org.apache.fontbox.ttf.TTFParser;
import org.apache.pdfbox.io.RandomAccessReadBuffer;
import org.apache.fontbox.ttf.TrueTypeCollection;
import org.apache.fontbox.ttf.TrueTypeFont;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.File;

/**
 * 中文字体加载。
 * <p>
 * PDF 里画中文必须嵌入字体，不能像 ASCII 那样用内置 Helvetica。
 * 默认优先宋/仿宋类字体，让定位框里的全角标点与模板底稿正文一样靠底；
 * 找不到时返回 null，由调用方报错。
 */
@Slf4j
@Component
public class CjkFontLoader {

    private static final String[] FALLBACKS = {
            "C:/Windows/Fonts/simfang.ttf",
            "C:/Windows/Fonts/simsun.ttc",
            "C:/Windows/Fonts/msyh.ttc",
            "C:/Windows/Fonts/simhei.ttf",
            "/usr/share/fonts/truetype/arphic/uming.ttc",
            "/usr/share/fonts/truetype/wqy/wqy-zenhei.ttc",
            "/usr/share/fonts/opentype/noto/NotoSansCJK-Regular.ttc",
            "/usr/share/fonts/truetype/opentype/noto/NotoSansCJK-Regular.ttc"
    };

    @Value("${document.render.font-path:C:/Windows/Fonts/simfang.ttf}")
    private String preferredPath;

    /** 在给定文档里加载一个可用的中文字体；失败返回 null */
    public PDFont load(PDDocument doc) {
        for (String path : candidates()) {
            File file = new File(path);
            if (!file.isFile()) {
                continue;
            }
            try {
                PDFont font = path.toLowerCase().endsWith(".ttc")
                        ? fromCollection(doc, file)
                        : fromSingle(doc, file);
                if (font != null) {
                    log.info("使用中文字体: {}", path);
                    return font;
                }
            } catch (Exception e) {
                log.debug("字体加载失败 {}: {}", path, e.getMessage());
            }
        }
        log.warn("未找到可用中文字体，无法绘制中文");
        return null;
    }

    private PDFont fromSingle(PDDocument doc, File file) throws Exception {
        byte[] bytes = java.nio.file.Files.readAllBytes(file.toPath());
        TrueTypeFont ttf = new TTFParser().parse(new RandomAccessReadBuffer(bytes));
        return PDType0Font.load(doc, ttf, true);
    }

    /** TTC 是字体集合，取其中第一个能加载的字重 */
    private PDFont fromCollection(PDDocument doc, File file) throws Exception {
        try (TrueTypeCollection collection = new TrueTypeCollection(file)) {
            PDFont[] holder = new PDFont[1];
            collection.processAllFonts(ttf -> {
                if (holder[0] != null) {
                    return;
                }
                try {
                    holder[0] = PDType0Font.load(doc, ttf, true);
                } catch (Exception e) {
                    log.debug("TTC 字重加载失败: {}", e.getMessage());
                }
            });
            return holder[0];
        }
    }

    private String[] candidates() {
        String[] list = new String[FALLBACKS.length + 1];
        list[0] = preferredPath;
        System.arraycopy(FALLBACKS, 0, list, 1, FALLBACKS.length);
        return list;
    }

    public void requireFont(PDFont font) {
        if (font == null) {
            throw new BusinessException("缺少中文字体，无法绘制中文（可在配置中指定 document.render.font-path）");
        }
    }
}

