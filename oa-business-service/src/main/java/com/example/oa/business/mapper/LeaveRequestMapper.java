package com.example.oa.business.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.example.oa.business.pojo.entity.LeaveRequest;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface LeaveRequestMapper extends BaseMapper<LeaveRequest> {

    /**
     * 审批迁移：带 from 条件，保证并发下同一张单只被批一次（B61 状态机出口之一）。
     *
     * @return 1=迁移成功，0=状态已变（调用方报"该申请已处理"并回滚事务）
     */
    @Update("UPDATE leave_request SET status = #{to}, approver_id = #{approverId}, approve_time = NOW(), "
            + "approve_comment = #{comment}, updated_at = NOW() "
            + "WHERE id = #{id} AND status = #{from}")
    int transitionApproval(@Param("id") String id,
                           @Param("from") String from,
                           @Param("to") String to,
                           @Param("approverId") String approverId,
                           @Param("comment") String comment);

    /**
     * 撤回/撤销迁移：带 from 条件，防止与审批并发时双写。
     *
     * @return 1=迁移成功，0=状态已变
     */
    @Update("UPDATE leave_request SET status = 'cancelled', updated_at = NOW() "
            + "WHERE id = #{id} AND status = #{from}")
    int transitionCancel(@Param("id") String id, @Param("from") String from);

    // ---------------------------------------------------------------- B60 逐级审批

    /**
     * 多级单推进一级（第 N 级批了 → 第 N+1 级）。
     * <p>
     * 带 {@code status='pending' AND current_level=#{fromLevel}} 条件：两级同时批时只有一个能推进。
     *
     * @return 1=推进成功，0=被别人抢先处理
     */
    @Update("UPDATE leave_request SET current_level = current_level + 1, updated_at = NOW() "
            + "WHERE id = #{id} AND status = 'pending' AND current_level = #{fromLevel} "
            + "AND total_levels > #{fromLevel}")
    int advanceLevel(@Param("id") String id, @Param("fromLevel") int fromLevel);

    /**
     * 最后一级批完 → approved（同事务里再由调用方扣额度、发事件）。
     *
     * @return 1=迁移成功，0=已被别人处理
     */
    @Update("UPDATE leave_request SET status = 'approved', approver_id = #{approverId}, approve_time = NOW(), "
            + "approve_comment = #{comment}, updated_at = NOW() "
            + "WHERE id = #{id} AND status = 'pending' AND current_level = #{fromLevel} "
            + "AND total_levels = #{fromLevel}")
    int transitionFinalApproval(@Param("id") String id,
                                @Param("fromLevel") int fromLevel,
                                @Param("approverId") String approverId,
                                @Param("comment") String comment);

    /**
     * B72：同一员工与目标区间重叠的 pending/approved 单（判定「时间冲突」用，只读）。
     * <p>
     * 不含自己（{@code excludeId}），所以「这单跟别人重了没有」不会被自己误判成冲突。
     */
    @Select("SELECT * FROM leave_request WHERE employee_id = #{employeeId} "
            + "AND status IN ('pending', 'approved') AND start_date <= #{endDate} "
            + "AND end_date >= #{startDate} AND id <> #{excludeId} ORDER BY start_date LIMIT 1")
    LeaveRequest selectOverlapping(@Param("employeeId") String employeeId,
                                   @Param("startDate") String startDate,
                                   @Param("endDate") String endDate,
                                   @Param("excludeId") String excludeId);

    /**
     * 待办并集（B60）：老单看「我是申请人直属上级」，新单看「我是当前级候选人」。
     * <p>
     * 新单用 {@code JSON_CONTAINS} 在 {@code candidates_json} 里找我，不依赖调用方先算候选池；
     * 老单用 {@code FIND_IN_SET} 传直属下属 id（空串时该分支不生效）。
     */
    @Select("<script>"
            + "SELECT l.* FROM leave_request l WHERE l.status = 'pending' AND ("
            + "<if test=\"subIdsCsv != null and subIdsCsv != ''\">"
            + "  (l.chain_json IS NULL AND FIND_IN_SET(l.employee_id, #{subIdsCsv})) OR "
            + "</if>"
            + "  (l.chain_json IS NOT NULL AND EXISTS ("
            + "     SELECT 1 FROM leave_approval_step s "
            + "      WHERE s.leave_id = l.id AND s.level = l.current_level AND s.decision = 'pending' "
            + "        AND JSON_CONTAINS(s.candidates_json, JSON_OBJECT('employeeId', #{employeeId}))"
            + "  ))"
            + ") ORDER BY l.created_at ASC"
            + "</script>")
    IPage<LeaveRequest> selectPendingPage(Page<LeaveRequest> page,
                                          @Param("employeeId") String employeeId,
                                          @Param("subIdsCsv") String subIdsCsv);
}
