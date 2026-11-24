package com.example.oa.business.document.extract;

import org.apache.poi.xwpf.usermodel.IBodyElement;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.apache.poi.xwpf.usermodel.XWPFTableCell;
import org.apache.poi.xwpf.usermodel.XWPFTableRow;

import java.io.IOException;
import java.io.InputStream;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 模板占位符解析（纯函数，无 Spring 依赖，便于单测）。
 * <p>
 * 只认 {@code ${key}}；段落与表格单元格都会扫描，按出现顺序去重。
 */
public final class PlaceholderParser {

    private static final Pattern PLACEHOLDER = Pattern.compile("\\$\\{([^}]{1,64})}");

    private PlaceholderParser() {
    }

    public static Set<String> parse(InputStream in) throws IOException {
        Set<String> keys = new LinkedHashSet<>();
        try (XWPFDocument doc = new XWPFDocument(in)) {
            // 按正文顺序遍历，段落与表格交错时才不会打乱字段顺序
            for (IBodyElement element : doc.getBodyElements()) {
                if (element instanceof XWPFParagraph p) {
                    collect(p.getText(), keys);
                } else if (element instanceof XWPFTable table) {
                    for (XWPFTableRow row : table.getRows()) {
                        for (XWPFTableCell cell : row.getTableCells()) {
                            collect(cell.getText(), keys);
                        }
                    }
                }
            }
        }
        return keys;
    }

    /** 从任意文本里截取占位符，供非 docx 场景复用 */
    public static Set<String> parseText(String text) {
        Set<String> keys = new LinkedHashSet<>();
        collect(text, keys);
        return keys;
    }

    private static void collect(String text, Set<String> keys) {
        if (text == null || text.isEmpty()) {
            return;
        }
        Matcher m = PLACEHOLDER.matcher(text);
        while (m.find()) {
            String key = m.group(1).trim();
            if (!key.isEmpty()) {
                keys.add(key);
            }
        }
    }
}
