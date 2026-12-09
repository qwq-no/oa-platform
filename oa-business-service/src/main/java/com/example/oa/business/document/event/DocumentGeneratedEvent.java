package com.example.oa.business.document.event;

/**
 * 生成成功事件（B63）。载荷口径见 task book §三：{@code fileId/templateId/generatedBy/verifyValid/signerId/certFingerprint}。
 * <p>
 * {@code eventId} 是 {@code domain_event} 行号，AFTER_COMMIT 消费者用它回写 done / failed。
 */
public record DocumentGeneratedEvent(
        String eventId,
        Long fileId,
        Long templateId,
        String generatedBy,
        Boolean verifyValid,
        String signerId,
        String certFingerprint) {
}
