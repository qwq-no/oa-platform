package com.example.oa.business.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.example.oa.business.pojo.entity.AiPlanRevision;
import org.apache.ibatis.annotations.Mapper;

/** Agent 方案历史版本（B72）：普通表，按 {@code (plan_id, revision)} 唯一。 */
@Mapper
public interface AiPlanRevisionMapper extends BaseMapper<AiPlanRevision> {
}
