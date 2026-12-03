package com.example.oa.business.document.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.oa.business.document.entity.DocFile;
import com.example.oa.business.document.entity.DocSeal;
import com.example.oa.business.document.entity.DocSealPos;
import com.example.oa.business.document.mapper.DocSealMapper;
import com.example.oa.business.document.mapper.DocSealPosMapper;
import com.example.oa.common.exception.BusinessException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/** 印章素材与盖章坐标。 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SealService {

    private final DocSealMapper sealMapper;
    private final DocSealPosMapper sealPosMapper;
    private final FileStorageService fileStorageService;

    @Transactional
    public DocSeal create(MultipartFile image, String name, String ownerId, Long deptId,
                          String shape, BigDecimal widthMm, BigDecimal heightMm) throws IOException {
        String fileName = image.getOriginalFilename() == null ? "" : image.getOriginalFilename().toLowerCase();
        if (!fileName.endsWith(".png")) {
            throw new BusinessException("印章图需为透明底 PNG");
        }
        // 印章名全局唯一：查重放在落盘之前，否则被拒绝的请求会留下孤儿文件
        String sealName = name == null ? "" : name.trim();
        if (sealName.isEmpty()) {
            throw new BusinessException("印章名称不能为空");
        }
        Long sameName = sealMapper.selectCount(new LambdaQueryWrapper<DocSeal>()
                .eq(DocSeal::getName, sealName));
        if (sameName != null && sameName > 0) {
            throw new BusinessException("印章名称已存在: " + sealName);
        }
        DocFile stored = fileStorageService.store(image, "seals", ownerId);
        DocSeal seal = new DocSeal();
        seal.setName(sealName);
        seal.setImagePath(stored.getFilePath());
        seal.setOwnerId(ownerId);
        seal.setDeptId(deptId);
        seal.setShape(shape == null || shape.isBlank() ? "CIRCLE" : shape.toUpperCase());
        seal.setWidthMm(widthMm == null ? BigDecimal.valueOf(42) : widthMm);
        seal.setHeightMm(heightMm == null ? seal.getWidthMm() : heightMm);
        seal.setActive(1);
        seal.setCreatedAt(LocalDateTime.now());
        sealMapper.insert(seal);
        return seal;
    }

    public List<DocSeal> list() {
        return sealMapper.selectList(new LambdaQueryWrapper<DocSeal>()
                .eq(DocSeal::getActive, 1).orderByDesc(DocSeal::getId));
    }

    public DocSeal require(Long id) {
        DocSeal seal = sealMapper.selectById(id);
        if (seal == null || !Integer.valueOf(1).equals(seal.getActive())) {
            throw new BusinessException("印章不存在或已停用: " + id);
        }
        return seal;
    }

    public byte[] imageOf(DocSeal seal) {
        try {
            return java.nio.file.Files.readAllBytes(
                    fileStorageService.root().resolve(seal.getImagePath()).normalize());
        } catch (IOException e) {
            throw new BusinessException("读取印章图失败: " + seal.getName());
        }
    }

    /** 按模板保存盖章坐标（每个模板一条，重复保存即覆盖） */
    @Transactional
    public DocSealPos savePosition(Long templateId, Long sealId, int page,
                                   BigDecimal xPct, BigDecimal yPct, BigDecimal diameterPct,
                                   BigDecimal diameterMm, BigDecimal opacity) {
        DocSealPos pos = sealPosMapper.selectOne(new LambdaQueryWrapper<DocSealPos>()
                .eq(DocSealPos::getTemplateId, templateId));
        if (pos == null) {
            pos = new DocSealPos();
            pos.setTemplateId(templateId);
            pos.setCreatedAt(LocalDateTime.now());
        }
        pos.setSealId(sealId);
        pos.setPage(page);
        // 百分比一律保留两位：界面上 14.583333% 这种小数没有意义
        pos.setXPct(round2(xPct));
        pos.setYPct(round2(yPct));
        // 物理尺寸优先：没有 mm 时才用百分比，保证老数据还能盖章
        if (diameterMm != null) {
            pos.setDiameterMm(diameterMm);
            pos.setDiameterPct(diameterPct != null ? diameterPct
                    : diameterMm.divide(BigDecimal.valueOf(210), 4, java.math.RoundingMode.HALF_UP)
                            .multiply(BigDecimal.valueOf(100)));
        } else {
            pos.setDiameterPct(diameterPct);
        }
        pos.setOpacity(opacity == null ? BigDecimal.ONE : opacity);
        if (pos.getId() == null) {
            sealPosMapper.insert(pos);
        } else {
            sealPosMapper.updateById(pos);
        }
        return pos;
    }

    public DocSealPos positionOf(Long templateId) {
        return sealPosMapper.selectOne(new LambdaQueryWrapper<DocSealPos>()
                .eq(DocSealPos::getTemplateId, templateId));
    }

    /** 百分比统一两位小数 */
    private BigDecimal round2(BigDecimal value) {
        return value == null ? null : value.setScale(2, java.math.RoundingMode.HALF_UP);
    }
}
