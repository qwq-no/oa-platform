package com.example.oa.business.document.exception;

import com.example.oa.business.document.vo.GenerateResultVO;
import com.example.oa.common.exception.BusinessException;
import lombok.Getter;

import java.util.List;

/**
 * 一键生成失败（B37）：带"停在哪一步"的步骤表，接口据此回 400。
 * <p>
 * 继承 {@link BusinessException} 是为了统一走业务异常的 200/code=0 兜底（万一没有被
 * 控制器局部处理）；正常路径由 {@code DocumentGenerateController} 的局部处理器
 * 改回 HTTP 400 并把 steps 放进 body。
 */
@Getter
public class GenerateException extends BusinessException {

    private final List<GenerateResultVO.Step> steps;

    public GenerateException(String msg, List<GenerateResultVO.Step> steps) {
        super(msg);
        this.steps = steps;
    }
}
