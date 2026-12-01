package com.example.oa.business.document.detect;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.contentstream.PDFGraphicsStreamEngine;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.graphics.image.PDImage;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;

import java.awt.geom.Point2D;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * PDF 表格几何：从矢量线条还原单元格网格。
 * <p>
 * 思路：表格在 PDF 里就是一堆水平/垂直线段。把这些线段按坐标合并成若干条长线，
 * 横线 × 竖线的交点就围出单元格；文字块按中心点归到某个格子里。
 * 有了网格，"标签右边的空格子"就是精确的值区域，不再需要"宽度按 28% 估"。
 * <p>
 * 这是探针版：只统计，不接主流程，先用真实语料看识别率。
 */
public class PdfTableGridExtractor {

    /** 合并共线时的容差（pt） */
    private static final float SNAP = 1.5f;
    /** 太短的线段当装饰（下划线、页眉横线），不算表格 */
    private static final float MIN_LEN = 8f;
    /** 栅格化精度：每 pt 几个像素 */
    private static final int RASTER = 2;
    /** 小于这个像素数的空白区域当噪声（约 4pt² ） */
    private static final int MIN_CELL_PIXELS = RASTER * RASTER * 16;

    public record Cell(float x, float y, float w, float h) {
        public boolean contains(float px, float py) {
            return px >= x - 1 && px <= x + w + 1 && py >= y - 1 && py <= y + h + 1;
        }
    }

    public record PageGrid(int page, float width, float height,
                           int horizontalLines, int verticalLines,
                           List<Cell> cells, int textBlocks, int textInCells) {
    }

    public List<PageGrid> analyze(PDDocument doc) throws IOException {
        List<PageGrid> pages = new ArrayList<>();
        for (int i = 0; i < doc.getNumberOfPages(); i++) {
            PDPage page = doc.getPage(i);
            LineCollector collector = new LineCollector(page);
            collector.processPage(page);
            // PDF 线条坐标原点在左下角，文字坐标（getYDirAdj）从页顶算，先统一成"顶部原点"
            float ph = page.getMediaBox().getHeight();
            List<float[]> hRaw = new ArrayList<>();
            for (float[] s : collector.hSegments) {
                hRaw.add(new float[]{s[0], s[1], ph - s[2]});
            }
            List<float[]> vRaw = new ArrayList<>();
            for (float[] s : collector.vSegments) {
                vRaw.add(new float[]{ph - s[1], ph - s[0], s[2]});
            }
            List<float[]> h = mergeHorizontal(hRaw);
            List<float[]> v = mergeVertical(vRaw);
            List<Cell> cells = buildCells(h, v, page.getMediaBox().getWidth(), page.getMediaBox().getHeight());

            List<TextPosition> positions = new ArrayList<>();
            PDFTextStripper stripper = new PDFTextStripper() {
                @Override
                protected void writeString(String text, List<TextPosition> textPositions) {
                    positions.addAll(textPositions);
                }
            };
            stripper.setSortByPosition(true);
            stripper.setStartPage(i + 1);
            stripper.setEndPage(i + 1);
            stripper.getText(doc);

            // getYDirAdj 是从页顶往下的，单元格坐标也用同一套
            int inCells = 0;
            for (TextPosition tp : positions) {
                if (tp.getUnicode() == null || tp.getUnicode().isBlank()) {
                    continue;
                }
                float cx = tp.getXDirAdj() + tp.getWidthDirAdj() / 2;
                float cy = tp.getYDirAdj();
                for (Cell c : cells) {
                    if (c.contains(cx, cy)) {
                        inCells++;
                        break;
                    }
                }
            }
            pages.add(new PageGrid(i + 1, page.getMediaBox().getWidth(), page.getMediaBox().getHeight(),
                    h.size(), v.size(), cells, positions.size(), inCells));
        }
        return pages;
    }

    // ---------- 线条收集 ----------

    static class LineCollector extends PDFGraphicsStreamEngine {
        final List<float[]> hSegments = new ArrayList<>();
        final List<float[]> vSegments = new ArrayList<>();
        private Point2D last;

        LineCollector(PDPage page) {
            super(page);
        }

        @Override
        public void appendRectangle(Point2D p0, Point2D p1, Point2D p2, Point2D p3) {
            add(p0, p1);
            add(p1, p2);
            add(p2, p3);
            add(p3, p0);
        }

        @Override
        public void moveTo(float x, float y) {
            last = new Point2D.Float(x, y);
        }

        @Override
        public void lineTo(float x, float y) {
            Point2D next = new Point2D.Float(x, y);
            if (last != null) {
                add(last, next);
            }
            last = next;
        }

        @Override
        public void curveTo(float x1, float y1, float x2, float y2, float x3, float y3) {
            last = new Point2D.Float(x3, y3);
        }

        @Override
        public void closePath() {
        }

        @Override
        public void endPath() {
        }

        @Override
        public void strokePath() {
        }

        @Override
        public void fillPath(int windingRule) {
        }

        @Override
        public void fillAndStrokePath(int windingRule) {
        }

        @Override
        public void clip(int windingRule) {
        }

        @Override
        public void drawImage(PDImage pdImage) {
        }

        @Override
        public void shadingFill(COSName shadingName) {
        }

        @Override
        public Point2D getCurrentPoint() {
            return last;
        }

        private void add(Point2D a, Point2D b) {
            float x1 = (float) a.getX();
            float y1 = (float) a.getY();
            float x2 = (float) b.getX();
            float y2 = (float) b.getY();
            if (Math.abs(y1 - y2) <= SNAP && Math.abs(x2 - x1) >= MIN_LEN) {
                hSegments.add(new float[]{Math.min(x1, x2), Math.max(x1, x2), y1});
            } else if (Math.abs(x1 - x2) <= SNAP && Math.abs(y2 - y1) >= MIN_LEN) {
                vSegments.add(new float[]{Math.min(y1, y2), Math.max(y1, y2), x1});
            }
        }
    }

    /** 同 y 的线段合并成一条，返回 [x1, x2, y] */
    static List<float[]> mergeHorizontal(List<float[]> segments) {
        Map<Integer, List<float[]>> byY = new LinkedHashMap<>();
        for (float[] s : segments) {
            byY.computeIfAbsent(Math.round(s[2] / SNAP), k -> new ArrayList<>()).add(s);
        }
        List<float[]> out = new ArrayList<>();
        for (List<float[]> group : byY.values()) {
            group.sort(Comparator.comparingDouble(a -> a[0]));
            float y = group.get(0)[2];
            float start = group.get(0)[0];
            float end = group.get(0)[1];
            for (int i = 1; i < group.size(); i++) {
                float[] s = group.get(i);
                if (s[0] <= end + 3f) {
                    end = Math.max(end, s[1]);
                } else {
                    out.add(new float[]{start, end, y});
                    start = s[0];
                    end = s[1];
                }
            }
            out.add(new float[]{start, end, y});
        }
        return out;
    }

    static List<float[]> mergeVertical(List<float[]> segments) {
        Map<Integer, List<float[]>> byX = new LinkedHashMap<>();
        for (float[] s : segments) {
            byX.computeIfAbsent(Math.round(s[2] / SNAP), k -> new ArrayList<>()).add(s);
        }
        List<float[]> out = new ArrayList<>();
        for (List<float[]> group : byX.values()) {
            group.sort(Comparator.comparingDouble(a -> a[0]));
            float x = group.get(0)[2];
            float start = group.get(0)[0];
            float end = group.get(0)[1];
            for (int i = 1; i < group.size(); i++) {
                float[] s = group.get(i);
                if (s[0] <= end + 3f) {
                    end = Math.max(end, s[1]);
                } else {
                    out.add(new float[]{start, end, x});
                    start = s[0];
                    end = s[1];
                }
            }
            out.add(new float[]{start, end, x});
        }
        return out;
    }

    /**
     * 由横竖线求单元格：把线栅格化成位图，再对空白做连通域分析。
     * <p>
     * 比"求相邻横竖线交点"稳：合并单元格、表套表都能自然处理——
     * 只要一块空白被线围住，它就是一个格子，不要求它恰好落在某个行列交叉上。
     *
     * @param h 横线 [x1, x2, y]（y 已换成顶部原点）
     * @param v 竖线 [y1, y2, x]
     */
    static List<Cell> buildCells(List<float[]> h, List<float[]> v, float pageW, float pageH) {
        List<Cell> cells = new ArrayList<>();
        if (h.isEmpty() || v.isEmpty()) {
            return cells;
        }
        int w = Math.max(2, Math.round(pageW * RASTER));
        int rows = Math.max(2, Math.round(pageH * RASTER));
        boolean[][] wall = new boolean[rows][w];

        for (float[] s : h) {
            int y = Math.round(s[2] * RASTER);
            int x1 = Math.max(0, Math.round(s[0] * RASTER));
            int x2 = Math.min(w - 1, Math.round(s[1] * RASTER));
            for (int x = x1; x <= x2; x++) {
                for (int dy = -1; dy <= 1; dy++) {
                    int yy = y + dy;
                    if (yy >= 0 && yy < rows) {
                        wall[yy][x] = true;
                    }
                }
            }
        }
        for (float[] s : v) {
            int x = Math.round(s[2] * RASTER);
            int y1 = Math.max(0, Math.round(s[0] * RASTER));
            int y2 = Math.min(rows - 1, Math.round(s[1] * RASTER));
            for (int y = y1; y <= y2; y++) {
                for (int dx = -1; dx <= 1; dx++) {
                    int xx = x + dx;
                    if (xx >= 0 && xx < w) {
                        wall[y][xx] = true;
                    }
                }
            }
        }

        boolean[][] seen = new boolean[rows][w];
        // 先从页面外侧灌一遍，把"表格外"的空白标记掉
        flood(wall, seen, 0, 0, null);

        for (int y = 0; y < rows; y++) {
            for (int x = 0; x < w; x++) {
                if (wall[y][x] || seen[y][x]) {
                    continue;
                }
                List<int[]> pixels = new ArrayList<>();
                flood(wall, seen, x, y, pixels);
                if (pixels.size() < MIN_CELL_PIXELS) {
                    continue;
                }
                int minX = Integer.MAX_VALUE;
                int maxX = 0;
                int minY = Integer.MAX_VALUE;
                int maxY = 0;
                for (int[] pt : pixels) {
                    minX = Math.min(minX, pt[0]);
                    maxX = Math.max(maxX, pt[0]);
                    minY = Math.min(minY, pt[1]);
                    maxY = Math.max(maxY, pt[1]);
                }
                cells.add(new Cell(minX / RASTER, minY / RASTER,
                        (maxX - minX) / RASTER, (maxY - minY) / RASTER));
            }
        }
        return cells;
    }

    /** 四连通泛洪；out 为 null 时只做标记不收集 */
    private static void flood(boolean[][] wall, boolean[][] seen, int sx, int sy, List<int[]> out) {
        int rows = wall.length;
        int w = wall[0].length;
        if (sx < 0 || sy < 0 || sx >= w || sy >= rows || wall[sy][sx] || seen[sy][sx]) {
            return;
        }
        java.util.ArrayDeque<int[]> queue = new java.util.ArrayDeque<>();
        queue.add(new int[]{sx, sy});
        seen[sy][sx] = true;
        while (!queue.isEmpty()) {
            int[] p = queue.poll();
            if (out != null) {
                out.add(p);
            }
            int nx = p[0] + 1;
            if (nx < w && !wall[p[1]][nx] && !seen[p[1]][nx]) {
                seen[p[1]][nx] = true;
                queue.add(new int[]{nx, p[1]});
            }
            nx = p[0] - 1;
            if (nx >= 0 && !wall[p[1]][nx] && !seen[p[1]][nx]) {
                seen[p[1]][nx] = true;
                queue.add(new int[]{nx, p[1]});
            }
            int ny = p[1] + 1;
            if (ny < rows && !wall[ny][p[0]] && !seen[ny][p[0]]) {
                seen[ny][p[0]] = true;
                queue.add(new int[]{p[0], ny});
            }
            ny = p[1] - 1;
            if (ny >= 0 && !wall[ny][p[0]] && !seen[ny][p[0]]) {
                seen[ny][p[0]] = true;
                queue.add(new int[]{p[0], ny});
            }
        }
    }

    /** 旧实现：要求四条边都完整覆盖，合并单元格会漏。保留以便对比。 */
    static List<Cell> buildCellsStrict(List<float[]> h, List<float[]> v) {
        List<Cell> cells = new ArrayList<>();
        if (h.size() < 2 || v.size() < 2) {
            return cells;
        }
        List<Float> ys = h.stream().map(a -> a[2]).distinct().sorted().toList();
        List<Float> xs = v.stream().map(a -> a[2]).distinct().sorted().toList();
        for (int yi = 0; yi + 1 < ys.size(); yi++) {
            float y1 = ys.get(yi);
            float y2 = ys.get(yi + 1);
            if (y2 - y1 < 4) {
                continue;
            }
            for (int xi = 0; xi + 1 < xs.size(); xi++) {
                float x1 = xs.get(xi);
                float x2 = xs.get(xi + 1);
                if (x2 - x1 < 4) {
                    continue;
                }
                if (hasHorizontal(h, y1, x1, x2) && hasHorizontal(h, y2, x1, x2)
                        && hasVertical(v, x1, y1, y2) && hasVertical(v, x2, y1, y2)) {
                    cells.add(new Cell(x1, y1, x2 - x1, y2 - y1));
                }
            }
        }
        return cells;
    }

    private static boolean hasHorizontal(List<float[]> h, float y, float from, float to) {
        for (float[] s : h) {
            if (Math.abs(s[2] - y) <= SNAP && s[0] <= from + 2 && s[1] >= to - 2) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasVertical(List<float[]> v, float x, float from, float to) {
        for (float[] s : v) {
            if (Math.abs(s[2] - x) <= SNAP && s[0] <= from + 2 && s[1] >= to - 2) {
                return true;
            }
        }
        return false;
    }

    /** 便捷：直接分析一个 PDF 文件 */
    public List<PageGrid> analyzeFile(java.nio.file.Path path) throws IOException {
        try (PDDocument doc = Loader.loadPDF(path.toFile())) {
            return analyze(doc);
        }
    }
}
