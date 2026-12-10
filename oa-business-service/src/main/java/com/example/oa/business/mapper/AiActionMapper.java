package com.example.oa.business.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.example.oa.business.pojo.entity.AiAction;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

/**
 * Agent 动作账本（B72）。
 * <p>
 * 执行入口靠 {@link #claim} 的「{@code proposed} → {@code running}」条件更新抢步：
 * 抢不到（并发/重复执行）就跳过，这正是幂等键之外的第二道闸。
 */
@Mapper
public interface AiActionMapper extends BaseMapper<AiAction> {

    @Select("SELECT * FROM ai_action WHERE plan_id = #{planId} AND plan_revision = #{revision} "
            + "ORDER BY step_no")
    java.util.List<AiAction> selectByRevision(@Param("planId") String planId,
                                              @Param("revision") int revision);

    /** 抢一步：只有 {@code proposed} 能被抢到。 */
    @Update("UPDATE ai_action SET status = 'running' WHERE id = #{id} AND status = 'proposed'")
    int claim(@Param("id") String id);

    @Update("UPDATE ai_action SET status = 'executed', after_json = #{after}, executed_at = NOW() "
            + "WHERE id = #{id} AND status = 'running'")
    int markExecuted(@Param("id") String id, @Param("after") String after);

    @Update("UPDATE ai_action SET status = 'failed', error = #{error}, executed_at = NOW() "
            + "WHERE id = #{id} AND status = 'running'")
    int markFailed(@Param("id") String id, @Param("error") String error);

    @Update("UPDATE ai_action SET status = 'compensated', compensation_json = #{compensation}, "
            + "executed_at = NOW() WHERE id = #{id} AND status = 'executed'")
    int markCompensated(@Param("id") String id, @Param("compensation") String compensation);
}
