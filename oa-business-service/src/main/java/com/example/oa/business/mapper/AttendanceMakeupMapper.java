package com.example.oa.business.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.example.oa.business.pojo.entity.AttendanceMakeup;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface AttendanceMakeupMapper extends BaseMapper<AttendanceMakeup> {

    /**
     * 审批迁移：带 from 条件，保证并发下同一张单只被批一次（B62 状态机出口之一）。
     *
     * @return 1=迁移成功，0=状态已变（调用方报"该申请已处理"并回滚事务）
     */
    @Update("UPDATE attendance_makeup SET status = #{to}, approver_id = #{approverId}, approve_time = NOW(), "
            + "approve_comment = #{comment}, updated_at = NOW() "
            + "WHERE id = #{id} AND status = #{from}")
    int transitionApproval(@Param("id") String id,
                           @Param("from") String from,
                           @Param("to") String to,
                           @Param("approverId") String approverId,
                           @Param("comment") String comment);

    /** 撤回：带 from 条件，防止与审批并发时双写。 */
    @Update("UPDATE attendance_makeup SET status = 'cancelled', updated_at = NOW() "
            + "WHERE id = #{id} AND status = #{from}")
    int transitionCancel(@Param("id") String id, @Param("from") String from);

    /** 当月已用次数（pending + approved），用于月度上限校验。 */
    @Select("SELECT COUNT(*) FROM attendance_makeup "
            + "WHERE employee_id = #{employeeId} AND DATE_FORMAT(check_date, '%Y-%m') = #{month} "
            + "AND status IN ('pending', 'approved')")
    int countOpenInMonth(@Param("employeeId") String employeeId, @Param("month") String month);
}
