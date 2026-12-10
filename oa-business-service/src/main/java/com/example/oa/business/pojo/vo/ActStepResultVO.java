package com.example.oa.business.pojo.vo;

import lombok.Data;

/** B72：单步执行结果。 */
@Data
public class ActStepResultVO {
    private Integer stepNo;
    private String actionType;
    /** executed / failed / skipped / needs_human */
    private String status;
    private Object result;
    private String error;
}
