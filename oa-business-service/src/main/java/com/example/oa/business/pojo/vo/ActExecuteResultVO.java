package com.example.oa.business.pojo.vo;

import lombok.Data;

import java.util.List;

/** B72：执行结果（逐条列，失败停在该步，不整体回滚）。 */
@Data
public class ActExecuteResultVO {
    private String planId;
    private String status;
    private List<ActStepResultVO> executed;
    /** 停在哪一步（null 表示全部处理完）。 */
    private Integer stoppedAt;
    private List<Integer> needsHuman;
}
