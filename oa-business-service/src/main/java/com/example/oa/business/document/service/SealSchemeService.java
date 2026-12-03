package com.example.oa.business.document.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.oa.business.document.entity.DocFile;
import com.example.oa.business.document.entity.DocSeal;
import com.example.oa.business.document.entity.DocSealScheme;
import com.example.oa.business.document.entity.DocSealSchemeItem;
import com.example.oa.business.document.mapper.DocSealSchemeItemMapper;
import com.example.oa.business.document.mapper.DocSealSchemeMapper;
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

    /** 方案里的一个章（接口层入参） */
    public record ItemInput(Long sealId, Integer page, BigDecimal xPct, BigDecimal yPct,
                            BigDecimal diameterPct, BigDecimal diameterMm, BigDecimal opacity) {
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
            out.add(item);
        }
        return out;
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
            rects.add(rectOf(item));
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

    private Rect rectOf(DocSealSchemeItem item) {
        DocSeal seal = sealService.require(item.getSealId());
        BigDecimal xMm = item.getPosX().multiply(PAGE_W_MM).divide(HUNDRED, 6, RoundingMode.HALF_UP);
        BigDecimal yMm = item.getPosY().multiply(PAGE_H_MM).divide(HUNDRED, 6, RoundingMode.HALF_UP);
        BigDecimal wMm = item.getDiameterMm() != null
                ? item.getDiameterMm()
                : item.getDiameterPct().multiply(PAGE_W_MM).divide(HUNDRED, 6, RoundingMode.HALF_UP);
        return new Rect(item.getPage(), seal.getName(), xMm, yMm, wMm, wMm.multiply(aspectOf(seal)));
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
        for (DocSealSchemeItem item : items) {
            DocSeal seal = sealService.require(item.getSealId());
            BigDecimal wMm = item.getDiameterMm() != null ? item.getDiameterMm() : seal.getWidthMm();
            BigDecimal hMm = item.getDiameterMm() != null ? item.getDiameterMm() : seal.getHeightMm();
            pdf = stampService.stamp(pdf, sealService.imageOf(seal),
                    item.getPage() == null ? 1 : item.getPage(),
                    item.getPosX(), item.getPosY(), wMm, hMm,
                    item.getDiameterPct(), item.getOpacity());
        }
        String name = source.getFileName() == null ? "document" : source.getFileName();
        int dot = name.lastIndexOf('.');
        String base = dot > 0 ? name.substring(0, dot) : name;
        return fileStorageService.store(pdf, base + "-stamped.pdf", "application/pdf", "stamped");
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
