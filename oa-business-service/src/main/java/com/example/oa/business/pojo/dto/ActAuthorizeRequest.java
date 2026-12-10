package com.example.oa.business.pojo.dto;

import lombok.Data;

/** B72：授权（方案里含「通过」类动作时必须手输「确认」）。 */
@Data
public class ActAuthorizeRequest {
    private String confirmText;
}
