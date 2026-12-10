package com.example.oa.business.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.example.oa.business.pojo.entity.AiPlan;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

/**
 * Agent 执行计划（B72）。
 * <p>
 * 所有状态迁移都带 {@code from} 条件：授权/执行/过期并发时只有一次能成功。
 */
@Mapper
public interface AiPlanMapper extends BaseMapper<AiPlan> {

    /** 条件迁移：{@code proposed → authorized}（授权）。 */
    @Update("UPDATE ai_plan SET status = #{to}, authorize_token = #{token}, authorized_at = NOW(), "
            + "updated_at = NOW() WHERE id = #{id} AND status = #{from}")
    int authorize(@Param("id") String id, @Param("from") String from, @Param("to") String to,
                  @Param("token") String token);

    /** 条件迁移：{@code authorized → running}（第一次执行时）。 */
    @Update("UPDATE ai_plan SET status = #{to}, updated_at = NOW() "
            + "WHERE id = #{id} AND status = #{from}")
    int transition(@Param("id") String id, @Param("from") String from, @Param("to") String to);

    /**
     * 重复授权 / 令牌过期后重新授权：只换令牌与授权时间，不改变 {@code authorized} 状态。
     * <p>
     * 前端刷新页面后拿不到旧令牌（GET 不回显），先调一次 authorize 即可拿回可执行令牌；
     * 平台仍要求「执行只能用一次」，由 {@code status=done} 兜住，不靠令牌次数。
     */
    @Update("UPDATE ai_plan SET authorize_token = #{token}, authorized_at = NOW(), updated_at = NOW() "
            + "WHERE id = #{id} AND status = 'authorized'")
    int reauthorize(@Param("id") String id, @Param("token") String token);

    /** 条件迁移：{@code authorized|running → done}。 */
    @Update("UPDATE ai_plan SET status = 'done', executed_at = NOW(), updated_at = NOW() "
            + "WHERE id = #{id} AND status IN ('authorized', 'running')")
    int finish(@Param("id") String id);

    /** 改方案：revision+1 并写新的 steps_json（只有 proposed 能改）。 */
    @Update("UPDATE ai_plan SET revision = revision + 1, steps_json = #{steps}, "
            + "current_step = #{currentStep}, updated_at = NOW() "
            + "WHERE id = #{id} AND status = 'proposed' AND revision = #{fromRevision}")
    int bumpRevision(@Param("id") String id, @Param("fromRevision") int fromRevision,
                     @Param("steps") String steps, @Param("currentStep") int currentStep);

    /** 过期：{@code proposed|authorized → expired}。 */
    @Update("UPDATE ai_plan SET status = 'expired', updated_at = NOW() "
            + "WHERE id = #{id} AND status IN ('proposed', 'authorized')")
    int expire(@Param("id") String id);

    /** 记录「下一步从哪开始」，重启后前端能续跑。 */
    @Update("UPDATE ai_plan SET current_step = #{step}, updated_at = NOW() WHERE id = #{id}")
    int updateCurrentStep(@Param("id") String id, @Param("step") int step);
}
