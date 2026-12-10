package com.example.oa.business.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.example.oa.business.pojo.entity.LeaveApprovalStep;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

/**
 * 请假逐级审批行（B60）。
 * <p>
 * 所有状态迁移都带条件（{@code decision='pending'} / {@code decision='waiting'}），
 * 并发下同一级只有一次能成功——与 {@code LeaveRequestMapper.transitionApproval} 同一思路。
 */
@Mapper
public interface LeaveApprovalStepMapper extends BaseMapper<LeaveApprovalStep> {

    @Select("SELECT * FROM leave_approval_step WHERE leave_id = #{leaveId} ORDER BY level")
    List<LeaveApprovalStep> selectByLeave(@Param("leaveId") String leaveId);

    /** 当前级置 waiting → pending（推进到下一级时调用）。 */
    @Update("UPDATE leave_approval_step SET decision = 'pending', updated_at = NOW() "
            + "WHERE leave_id = #{leaveId} AND level = #{level} AND decision = 'waiting'")
    int activate(@Param("leaveId") String leaveId, @Param("level") int level);

    /** 当前级处理（approved / rejected）：只有 pending 能被处理，rows=0 说明已被别人处理。 */
    @Update("UPDATE leave_approval_step SET decision = #{decision}, decided_by = #{decidedBy}, "
            + "`comment` = #{comment}, decided_at = NOW(), updated_at = NOW() "
            + "WHERE leave_id = #{leaveId} AND level = #{level} AND decision = 'pending'")
    int decide(@Param("leaveId") String leaveId,
               @Param("level") int level,
               @Param("decision") String decision,
               @Param("decidedBy") String decidedBy,
               @Param("comment") String comment);

    /** 驳回/撤回：当前级之后（含当前级）未处理的行全部 cancelled。 */
    @Update("UPDATE leave_approval_step SET decision = 'cancelled', updated_at = NOW() "
            + "WHERE leave_id = #{leaveId} AND level >= #{fromLevel} AND decision IN ('waiting', 'pending')")
    int cancelFrom(@Param("leaveId") String leaveId, @Param("fromLevel") int fromLevel);
}
