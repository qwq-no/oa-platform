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

import java.math.BigDecimal;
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
        for (ItemInput in : items) {
            if (in.sealId() == null) {
                throw new BusinessException("方案里有印章没选");
            }
            sealService.require(in.sealId());
            DocSealSchemeItem item = new DocSealSchemeItem();
            item.setSchemeId(scheme.getId());
            item.setSealId(in.sealId());
            item.setPage(in.page() == null ? 1 : in.page());
            item.setXPct(in.xPct() == null ? BigDecimal.ZERO : in.xPct());
            item.setYPct(in.yPct() == null ? BigDecimal.ZERO : in.yPct());
            item.setDiameterPct(in.diameterPct());
            item.setDiameterMm(in.diameterMm());
            item.setOpacity(in.opacity() == null ? BigDecimal.ONE : in.opacity());
            itemMapper.insert(item);
        }
        return view(scheme);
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
                    item.getXPct(), item.getYPct(), wMm, hMm,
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
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("id", scheme.getId());
        body.put("templateId", scheme.getTemplateId());
        body.put("name", scheme.getName());
        body.put("sortNo", scheme.getSortNo());
        body.put("items", items);
        return body;
    }
}
