package com.example.oa.business.document.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.oa.business.document.entity.DocSealApply;
import com.example.oa.business.document.mapper.DocSealApplyMapper;
import com.example.oa.common.exception.BusinessException;
import com.example.oa.common.exception.PermissionDeniedException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * 用印申请与审批。
 * <p>
 * 核心约束在 {@link #validateForStamp}：盖章必须凭一张 APPROVED 的申请单，
 * 且文件、印章与申请内容一致，用后置为 USED 不可复用。
 * 这是服务端强制点——前端隐藏按钮不算数。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SealApplyService {

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("yyyyMMdd");

    private final DocSealApplyMapper applyMapper;

    @Transactional
    public DocSealApply create(Long fileId, Long sealId, String reason, int copies,
                               String applicantId, Long deptId) {
        if (reason == null || reason.isBlank()) {
            throw new BusinessException("用印事由必填");
        }
        DocSealApply apply = new DocSealApply();
        apply.setBizNo(nextBizNo());
        apply.setFileId(fileId);
        apply.setSealId(sealId);
        apply.setApplicantId(applicantId);
        apply.setDeptId(deptId);
        apply.setReason(reason.trim());
        apply.setCopies(Math.max(1, copies));
        apply.setStatus(DocSealApply.SUBMITTED);
        apply.setCreatedAt(LocalDateTime.now());
        apply.setUpdatedAt(LocalDateTime.now());
        applyMapper.insert(apply);
        log.info("用印申请已提交：{} file={} seal={} by {}", apply.getBizNo(), fileId, sealId, applicantId);
        return apply;
    }

    @Transactional
    public DocSealApply approve(Long id, String approverId) {
        DocSealApply apply = require(id);
        if (!DocSealApply.SUBMITTED.equals(apply.getStatus())) {
            throw new BusinessException("只有待审批的申请可以审批，当前状态: " + apply.getStatus());
        }
        apply.setStatus(DocSealApply.APPROVED);
        apply.setApproverId(approverId);
        apply.setApprovedAt(LocalDateTime.now());
        apply.setUpdatedAt(LocalDateTime.now());
        applyMapper.updateById(apply);
        return apply;
    }

    @Transactional
    public DocSealApply reject(Long id, String approverId, String reason) {
        DocSealApply apply = require(id);
        if (!DocSealApply.SUBMITTED.equals(apply.getStatus())) {
            throw new BusinessException("只有待审批的申请可以驳回");
        }
        apply.setStatus(DocSealApply.REJECTED);
        apply.setApproverId(approverId);
        apply.setRejectReason(reason);
        apply.setUpdatedAt(LocalDateTime.now());
        applyMapper.updateById(apply);
        return apply;
    }

    /** 盖章前的强制校验：返回已批准的申请单 */
    public DocSealApply validateForStamp(Long applyId, Long fileId, Long sealId) {
        DocSealApply apply = require(applyId);
        if (!DocSealApply.APPROVED.equals(apply.getStatus())) {
            throw new BusinessException("申请单未通过审批（当前状态 " + apply.getStatus() + "），不能盖章");
        }
        if (!apply.getFileId().equals(fileId)) {
            throw new BusinessException("申请单与待盖章文件不一致");
        }
        if (!apply.getSealId().equals(sealId)) {
            throw new BusinessException("申请单与所用印章不一致");
        }
        return apply;
    }

    /** 盖章成功后置为 USED，防止一张申请单重复用印 */
    @Transactional
    public void markUsed(Long applyId, Long stampedFileId) {
        DocSealApply apply = require(applyId);
        apply.setStatus(DocSealApply.USED);
        apply.setStampedFileId(stampedFileId);
        apply.setUpdatedAt(LocalDateTime.now());
        applyMapper.updateById(apply);
    }

    public List<DocSealApply> listMine(String applicantId) {
        return applyMapper.selectList(new LambdaQueryWrapper<DocSealApply>()
                .eq(DocSealApply::getApplicantId, applicantId)
                .orderByDesc(DocSealApply::getId));
    }

    public List<DocSealApply> listPending() {
        return applyMapper.selectList(new LambdaQueryWrapper<DocSealApply>()
                .eq(DocSealApply::getStatus, DocSealApply.SUBMITTED)
                .orderByAsc(DocSealApply::getId));
    }

    public DocSealApply require(Long id) {
        DocSealApply apply = applyMapper.selectById(id);
        if (apply == null) {
            throw new BusinessException("申请单不存在: " + id);
        }
        return apply;
    }

    public void ensureOwner(DocSealApply apply, String userId) {
        if (!apply.getApplicantId().equals(userId)) {
            throw new PermissionDeniedException();
        }
    }

    private String nextBizNo() {
        String day = LocalDate.now().format(DAY);
        String prefix = "YJ-" + day + "-";
        Long count = applyMapper.selectCount(new LambdaQueryWrapper<DocSealApply>()
                .likeRight(DocSealApply::getBizNo, prefix));
        long seq = (count == null ? 0 : count) + 1;
        return prefix + String.format("%04d", seq);
    }
}
