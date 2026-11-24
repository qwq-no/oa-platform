package com.example.oa.business.document.service;

import com.example.oa.business.document.entity.DocSealApply;
import com.example.oa.business.document.mapper.DocSealApplyMapper;
import com.example.oa.common.exception.BusinessException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

/**
 * 用印申请的状态与一致性校验。
 * <p>
 * 重点不是 CRUD，而是"盖章前必须满足什么"——这四条任何一条不成立都必须拒绝。
 */
class SealApplyServiceTest {

    private DocSealApplyMapper mapper;
    private SealApplyService service;

    @BeforeEach
    void setUp() {
        mapper = Mockito.mock(DocSealApplyMapper.class);
        service = new SealApplyService(mapper);
    }

    private DocSealApply apply(String status, long fileId, long sealId) {
        DocSealApply apply = new DocSealApply();
        apply.setId(1L);
        apply.setBizNo("YJ-20261124-0001");
        apply.setStatus(status);
        apply.setFileId(fileId);
        apply.setSealId(sealId);
        apply.setApplicantId("u5");
        return apply;
    }

    @Test
    void 已批准的申请且文件印章一致时通过() {
        when(mapper.selectById(1L)).thenReturn(apply(DocSealApply.APPROVED, 10L, 2L));

        DocSealApply result = service.validateForStamp(1L, 10L, 2L);

        assertThat(result.getBizNo()).isEqualTo("YJ-20261124-0001");
    }

    @Test
    void 未批准的申请不能盖章() {
        when(mapper.selectById(1L)).thenReturn(apply(DocSealApply.SUBMITTED, 10L, 2L));

        assertThatThrownBy(() -> service.validateForStamp(1L, 10L, 2L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("未通过审批");
    }

    @Test
    void 已使用过的申请不能重复盖章() {
        when(mapper.selectById(1L)).thenReturn(apply(DocSealApply.USED, 10L, 2L));

        assertThatThrownBy(() -> service.validateForStamp(1L, 10L, 2L))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void 文件与申请不一致时拒绝_防止拿A的批文盖B的文件() {
        when(mapper.selectById(1L)).thenReturn(apply(DocSealApply.APPROVED, 10L, 2L));

        assertThatThrownBy(() -> service.validateForStamp(1L, 99L, 2L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("文件不一致");
    }

    @Test
    void 印章与申请不一致时拒绝() {
        when(mapper.selectById(1L)).thenReturn(apply(DocSealApply.APPROVED, 10L, 2L));

        assertThatThrownBy(() -> service.validateForStamp(1L, 10L, 7L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("印章不一致");
    }

    @Test
    void 只有提交状态可以审批() {
        when(mapper.selectById(1L)).thenReturn(apply(DocSealApply.REJECTED, 10L, 2L));

        assertThatThrownBy(() -> service.approve(1L, "u4"))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("只有待审批");
    }

    @Test
    void 非申请人查看申请单被拒绝() {
        DocSealApply apply = apply(DocSealApply.SUBMITTED, 10L, 2L);

        assertThatThrownBy(() -> service.ensureOwner(apply, "u9"))
                .isInstanceOf(com.example.oa.common.exception.PermissionDeniedException.class);
    }
}
