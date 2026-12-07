package com.example.oa.business.document.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.oa.business.document.entity.DocFile;
import com.example.oa.business.document.entity.DocSeal;
import com.example.oa.business.document.entity.DocSealScheme;
import com.example.oa.business.document.entity.DocSealSchemeItem;
import com.example.oa.business.document.mapper.DocSealSchemeItemMapper;
import com.example.oa.business.document.mapper.DocSealSchemeMapper;
import com.example.oa.business.document.support.PdfPages;
import com.example.oa.common.exception.BusinessException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 印章方案：一个文档模板可以配多套「印章 + 位置」，盖章时整方案套用。
 * <p>
 * 设置页负责配方案，生成页只管选一个方案——位置不在盖章页调。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SealSchemeService {

    private final DocSealSchemeMapper schemeMapper;
    private final DocSealSchemeItemMapper itemMapper;
    private final TemplateService templateService;
    private final SealService sealService;
    private final StampService stampService;
    private final FileStorageService fileStorageService;
    private final DocumentAccessGuard accessGuard;

    /** 骑缝方向：普通章 / 跨右缘（page + page+1）/ 跨左缘（page-1 + page） */
    public enum RidgeSide {
        NONE, RIGHT, LEFT
    }

    /** 方案里的一个章（接口层入参） */
    public record ItemInput(Long sealId, Integer page, BigDecimal xPct, BigDecimal yPct,
                            BigDecimal diameterPct, BigDecimal diameterMm, BigDecimal opacity,
                            Boolean ridge, String ridgeSide) {

        /** 兼容 B04 及更早的调用方：只有旧 ridge 布尔 */
        public ItemInput(Long sealId, Integer page, BigDecimal xPct, BigDecimal yPct,
                         BigDecimal diameterPct, BigDecimal diameterMm, BigDecimal opacity,
                         Boolean ridge) {
            this(sealId, page, xPct, yPct, diameterPct, diameterMm, opacity, ridge, null);
        }

        /** 兼容 B03 及更早的调用方：不传 ridge 就是普通条目 */
        public ItemInput(Long sealId, Integer page, BigDecimal xPct, BigDecimal yPct,
                         BigDecimal diameterPct, BigDecimal diameterMm, BigDecimal opacity) {
            this(sealId, page, xPct, yPct, diameterPct, diameterMm, opacity, null, null);
        }
    }

    /** 纸面矩形（毫米），只用于重叠判定 */
    private record Rect(int page, String name, BigDecimal xMm, BigDecimal yMm,
                        BigDecimal wMm, BigDecimal hMm) {
    }

    private static final BigDecimal PAGE_W_MM = BigDecimal.valueOf(210);
    private static final BigDecimal PAGE_H_MM = BigDecimal.valueOf(297);
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);
    private static final BigDecimal DEFAULT_DIAMETER_MM = BigDecimal.valueOf(42);
    /** 贴边不算重叠：两个方向的重叠都要超过这个容差 */
    private static final BigDecimal TOLERANCE_MM = new BigDecimal("0.5");

    public List<Map<String, Object>> list(Long templateId) {
        List<DocSealScheme> schemes = schemeMapper.selectList(new LambdaQueryWrapper<DocSealScheme>()
                .eq(DocSealScheme::getTemplateId, templateId)
                .orderByAsc(DocSealScheme::getSortNo)
                .orderByAsc(DocSealScheme::getId));
        List<Map<String, Object>> out = new ArrayList<>();
        for (DocSealScheme scheme : schemes) {
            out.add(view(scheme));
        }
        return out;
    }

    /** 整方案保存：给了 id 就覆盖该方案，否则新建 */
    @Transactional
    public Map<String, Object> save(Long templateId, Long id, String name, List<ItemInput> items) {
        templateService.require(templateId);
        if (name == null || name.isBlank()) {
            throw new BusinessException("方案名不能为空");
        }
        if (items == null || items.isEmpty()) {
            throw new BusinessException("一套方案至少放一个印章");
        }
        // 先算几何、再写库：重叠/归一都在任何 insert/delete 之前完成
        List<DocSealSchemeItem> prepared = prepare(items);
        checkOverlap(prepared);
        DocSealScheme scheme;
        if (id != null) {
            scheme = schemeMapper.selectById(id);
            if (scheme == null || !templateId.equals(scheme.getTemplateId())) {
                throw new BusinessException("方案不存在");
            }
            scheme.setName(name.trim());
            schemeMapper.updateById(scheme);
            itemMapper.delete(new LambdaQueryWrapper<DocSealSchemeItem>()
                    .eq(DocSealSchemeItem::getSchemeId, id));
        } else {
            scheme = new DocSealScheme();
            scheme.setTemplateId(templateId);
            scheme.setName(name.trim());
            scheme.setSortNo((int) (schemeMapper.selectCount(new LambdaQueryWrapper<DocSealScheme>()
                    .eq(DocSealScheme::getTemplateId, templateId)) + 1));
            schemeMapper.insert(scheme);
        }
        for (DocSealSchemeItem item : prepared) {
            item.setSchemeId(scheme.getId());
            itemMapper.insert(item);
        }
        return view(scheme);
    }

    /** 校验 + 归一：印章存在、页码/坐标兜底、直径口径统一（pct 与 mm 至少有一个有值） */
    private List<DocSealSchemeItem> prepare(List<ItemInput> items) {
        List<DocSealSchemeItem> out = new ArrayList<>();
        for (ItemInput in : items) {
            if (in.sealId() == null) {
                throw new BusinessException("方案里有印章没选");
            }
            sealService.require(in.sealId());
            DocSealSchemeItem item = new DocSealSchemeItem();
            item.setSealId(in.sealId());
            item.setPage(in.page() == null ? 1 : in.page());
            item.setPosX(in.xPct() == null ? BigDecimal.ZERO : in.xPct());
            item.setPosY(in.yPct() == null ? BigDecimal.ZERO : in.yPct());
            item.setDiameterMm(in.diameterMm());
            item.setDiameterPct(diameterPctOf(in.diameterPct(), in.diameterMm()));
            item.setOpacity(in.opacity() == null ? BigDecimal.ONE : in.opacity());
            RidgeSide side = sideOf(in.ridgeSide(), in.ridge());
            int page = item.getPage();
            if (side == RidgeSide.RIGHT && page < 1) {
                throw new BusinessException("骑缝章的页码必须从 1 开始");
            }
            if (side == RidgeSide.LEFT && page < 2) {
                throw new BusinessException("左骑缝需要第 " + (page - 1) + " 页，当前是第 " + page + " 页");
            }
            item.setRidgeSide(side.name());
            // ridge 只为兼容旧数据/旧查询保留，方向以 ridgeSide 为准
            item.setRidge(side == RidgeSide.NONE ? 0 : 1);
            out.add(item);
        }
        return out;
    }

    /** 旧 ridge 布尔 + 新 ridgeSide 字符串统一成一个方向；非法值直接拒绝 */
    private RidgeSide sideOf(String ridgeSide, Boolean legacyRidge) {
        if (ridgeSide == null || ridgeSide.isBlank()) {
            return Boolean.TRUE.equals(legacyRidge) ? RidgeSide.RIGHT : RidgeSide.NONE;
        }
        try {
            return RidgeSide.valueOf(ridgeSide.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new BusinessException("ridgeSide 只能是 NONE/RIGHT/LEFT，当前是 " + ridgeSide);
        }
    }

    private RidgeSide sideOf(DocSealSchemeItem item) {
        return sideOf(item.getRidgeSide(), Integer.valueOf(1).equals(item.getRidge()));
    }

    /** 百分比直径的口径：有 pct 就用 pct；否则按 mm（缺省 42mm）折算到 210mm 页宽 */
    private BigDecimal diameterPctOf(BigDecimal pct, BigDecimal mm) {
        if (pct != null) {
            return pct;
        }
        BigDecimal wMm = mm != null ? mm : DEFAULT_DIAMETER_MM;
        return wMm.multiply(HUNDRED).divide(PAGE_W_MM, 4, RoundingMode.HALF_UP);
    }

    /** 同页两两比较纸面矩形；两个方向都超过 0.5mm 才算重叠 */
    private void checkOverlap(List<DocSealSchemeItem> items) {
        List<Rect> rects = new ArrayList<>();
        for (DocSealSchemeItem item : items) {
            rects.addAll(rectsOf(item));
        }
        for (int i = 0; i < rects.size(); i++) {
            for (int j = i + 1; j < rects.size(); j++) {
                Rect a = rects.get(i);
                Rect b = rects.get(j);
                if (a.page() != b.page()) {
                    continue;
                }
                BigDecimal overlapW = a.xMm().add(a.wMm()).min(b.xMm().add(b.wMm()))
                        .subtract(a.xMm().max(b.xMm()));
                BigDecimal overlapH = a.yMm().add(a.hMm()).min(b.yMm().add(b.hMm()))
                        .subtract(a.yMm().max(b.yMm()));
                if (overlapW.compareTo(TOLERANCE_MM) > 0 && overlapH.compareTo(TOLERANCE_MM) > 0) {
                    throw new BusinessException("第 " + a.page() + " 页的「" + a.name() + "」和「"
                            + b.name() + "」重叠了，挪开其中一个");
                }
            }
        }
    }

    /**
     * 纸面矩形：普通条目一块；骑缝条目两块可见半块（第 page 页右缘 + 第 page+1 页左缘）。
     * 骑缝的 x_pct 不参与定位，只作兼容占位；两半同 y、同宽、不留缝。
     */
    private List<Rect> rectsOf(DocSealSchemeItem item) {
        DocSeal seal = sealService.require(item.getSealId());
        BigDecimal yMm = item.getPosY().multiply(PAGE_H_MM).divide(HUNDRED, 6, RoundingMode.HALF_UP);
        BigDecimal wMm = item.getDiameterMm() != null
                ? item.getDiameterMm()
                : item.getDiameterPct().multiply(PAGE_W_MM).divide(HUNDRED, 6, RoundingMode.HALF_UP);
        BigDecimal hMm = wMm.multiply(aspectOf(seal));
        RidgeSide side = sideOf(item);
        if (side != RidgeSide.NONE) {
            // 两半同 y、同宽、不留缝：RIGHT 露在 page 右缘 + page+1 左缘；LEFT 露在 page 左缘 + page-1 右缘
            BigDecimal half = wMm.divide(BigDecimal.valueOf(2), 6, RoundingMode.HALF_UP);
            int cut = side == RidgeSide.RIGHT ? item.getPage() : item.getPage() - 1;
            return List.of(
                    new Rect(cut, seal.getName(), PAGE_W_MM.subtract(half), yMm, half, hMm),
                    new Rect(cut + 1, seal.getName(), BigDecimal.ZERO, yMm, half, hMm));
        }
        BigDecimal xMm = item.getPosX().multiply(PAGE_W_MM).divide(HUNDRED, 6, RoundingMode.HALF_UP);
        return List.of(new Rect(item.getPage(), seal.getName(), xMm, yMm, wMm, hMm));
    }

    /** 页数实现只有一份，在 {@link PdfPages}（预览接口也用它） */
    private int pageCountOf(byte[] pdf) {
        return PdfPages.count(pdf);
    }

    /** 图高 / 图宽：方形章是 1，长方形按图片真实比例 */
    private BigDecimal aspectOf(DocSeal seal) {
        try {
            BufferedImage img = ImageIO.read(new ByteArrayInputStream(sealService.imageOf(seal)));
            if (img == null || img.getWidth() <= 0) {
                return BigDecimal.ONE;
            }
            return BigDecimal.valueOf(img.getHeight())
                    .divide(BigDecimal.valueOf(img.getWidth()), 6, RoundingMode.HALF_UP);
        } catch (Exception e) {
            log.warn("读印章图失败，重叠判定按正方形处理: {}", seal.getName());
            return BigDecimal.ONE;
        }
    }


    @Transactional
    public void delete(Long id) {
        itemMapper.delete(new LambdaQueryWrapper<DocSealSchemeItem>()
                .eq(DocSealSchemeItem::getSchemeId, id));
        schemeMapper.deleteById(id);
    }

    /** 按方案盖章：方案里有几个章就盖几个，全部一次写完再落盘 */
    public DocFile stampByScheme(Long fileId, Long schemeId) throws Exception {
        DocSealScheme scheme = schemeMapper.selectById(schemeId);
        if (scheme == null) {
            throw new BusinessException("印章方案不存在");
        }
        List<DocSealSchemeItem> items = itemMapper.selectList(new LambdaQueryWrapper<DocSealSchemeItem>()
                .eq(DocSealSchemeItem::getSchemeId, schemeId)
                .orderByAsc(DocSealSchemeItem::getId));
        if (items.isEmpty()) {
            throw new BusinessException("这套方案里没有印章");
        }
        DocFile source = fileStorageService.require(fileId);
        accessGuard.check(source);
        byte[] pdf = Files.readAllBytes(fileStorageService.pathOf(source));
        int totalPages = pageCountOf(pdf);
        for (DocSealSchemeItem item : items) {
            DocSeal seal = sealService.require(item.getSealId());
            BigDecimal wMm = item.getDiameterMm() != null ? item.getDiameterMm() : seal.getWidthMm();
            BigDecimal hMm = item.getDiameterMm() != null ? item.getDiameterMm() : seal.getHeightMm();
            int page = item.getPage() == null ? 1 : item.getPage();
            RidgeSide side = sideOf(item);
            if (side == RidgeSide.RIGHT) {
                // 骑缝（右）：第 page 页右缘露左半，第 page+1 页左缘露右半
                if (page < 1) {
                    throw new BusinessException("骑缝章的页码必须从 1 开始");
                }
                if (page + 1 > totalPages) {
                    throw new BusinessException("骑缝章需要第 " + page + " 页和第 " + (page + 1)
                            + " 页，文档只有 " + totalPages + " 页");
                }
                pdf = stampService.stampClipped(pdf, sealService.imageOf(seal), page, item.getPosY(),
                        wMm, hMm, item.getDiameterPct(), item.getOpacity(), StampService.Half.LEFT);
                pdf = stampService.stampClipped(pdf, sealService.imageOf(seal), page + 1, item.getPosY(),
                        wMm, hMm, item.getDiameterPct(), item.getOpacity(), StampService.Half.RIGHT);
            } else if (side == RidgeSide.LEFT) {
                // 骑缝（左）：第 page 页左缘露右半，第 page-1 页右缘露左半
                if (page - 1 < 1) {
                    throw new BusinessException("左骑缝需要第 " + (page - 1) + " 页，当前是第 " + page + " 页");
                }
                if (page > totalPages) {
                    throw new BusinessException("左骑缝需要第 " + (page - 1) + " 页和第 " + page
                            + " 页，文档只有 " + totalPages + " 页");
                }
                pdf = stampService.stampClipped(pdf, sealService.imageOf(seal), page - 1, item.getPosY(),
                        wMm, hMm, item.getDiameterPct(), item.getOpacity(), StampService.Half.LEFT);
                pdf = stampService.stampClipped(pdf, sealService.imageOf(seal), page, item.getPosY(),
                        wMm, hMm, item.getDiameterPct(), item.getOpacity(), StampService.Half.RIGHT);
            } else {
                pdf = stampService.stamp(pdf, sealService.imageOf(seal), page,
                        item.getPosX(), item.getPosY(), wMm, hMm,
                        item.getDiameterPct(), item.getOpacity());
            }
        }
        String name = source.getFileName() == null ? "document" : source.getFileName();
        int dot = name.lastIndexOf('.');
        String base = dot > 0 ? name.substring(0, dot) : name;
        return fileStorageService.store(pdf, base + "-stamped.pdf", "application/pdf", "stamped");
    }

    /**
     * 按方案盖章，并校验方案属于该模板（B37 一键生成用）。
     * <p>
     * 一键生成的 schemeId 从请求来，必须和 templateId 对上：否则会把 A 模板的章盖到
     * B 模板的文件上——两者页数与版式不同，章的位置就是错的。
     */
    public DocFile stampByScheme(Long fileId, Long schemeId, Long templateId) throws Exception {
        requireOfTemplate(schemeId, templateId);
        return stampByScheme(fileId, schemeId);
    }

    /** 方案存在且归属该模板，否则抛业务异常（一键生成的入口校验） */
    public DocSealScheme requireOfTemplate(Long schemeId, Long templateId) {
        DocSealScheme scheme = schemeMapper.selectById(schemeId);
        if (scheme == null) {
            throw new BusinessException("印章方案不存在");
        }
        if (templateId != null && !templateId.equals(scheme.getTemplateId())) {
            throw new BusinessException("方案不属于该模板");
        }
        return scheme;
    }

    private Map<String, Object> view(DocSealScheme scheme) {
        List<DocSealSchemeItem> items = itemMapper.selectList(new LambdaQueryWrapper<DocSealSchemeItem>()
                .eq(DocSealSchemeItem::getSchemeId, scheme.getId())
                .orderByAsc(DocSealSchemeItem::getId));
        // 存量数据里 diameterPct 可能为空（早期前端没传），返回前补全，前端不必再兼容
        for (DocSealSchemeItem item : items) {
            if (item.getDiameterPct() == null) {
                item.setDiameterPct(diameterPctOf(null, item.getDiameterMm()));
            }
            if (item.getRidge() == null) {
                item.setRidge(0);
            }
            // 存量行只有 ridge（迁移前）或 ridge_side 为空：统一补齐方向，前端只认 ridgeSide
            if (item.getRidgeSide() == null || item.getRidgeSide().isBlank()) {
                item.setRidgeSide(sideOf(item.getRidgeSide(), Integer.valueOf(1).equals(item.getRidge())).name());
            }
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("id", scheme.getId());
        body.put("templateId", scheme.getTemplateId());
        body.put("name", scheme.getName());
        body.put("sortNo", scheme.getSortNo());
        body.put("items", items);
        return body;
    }
}
