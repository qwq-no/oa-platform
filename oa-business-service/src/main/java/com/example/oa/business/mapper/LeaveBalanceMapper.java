package com.example.oa.business.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.example.oa.business.pojo.entity.LeaveBalance;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

import java.math.BigDecimal;

@Mapper
public interface LeaveBalanceMapper extends BaseMapper<LeaveBalance> {

    /**
     * 建账（幂等）：并发建账只会成功一次，调用方之后按唯一键回读。
     */
    @Insert("INSERT INTO leave_balance (id, employee_id, leave_type, year, total_days, used_days, version) "
            + "VALUES (#{id}, #{employeeId}, #{leaveType}, #{year}, #{totalDays}, 0, 0) "
            + "ON DUPLICATE KEY UPDATE id = id")
    int insertIgnore(LeaveBalance balance);

    /**
     * 乐观锁扣减：version 不匹配说明有并发改动；used+days 超 total 则拒绝（不允许负余额）。
     *
     * @return 1=成功，0=版本冲突或余额不足（调用方重读后再判）
     */
    @Update("UPDATE leave_balance SET used_days = used_days + #{days}, version = version + 1 "
            + "WHERE id = #{id} AND version = #{version} AND used_days + #{days} <= total_days")
    int deduct(@Param("id") String id, @Param("days") BigDecimal days, @Param("version") int version);

    /**
     * 回滚（撤回/撤销）：下限 0，不出现负已用天数。
     */
    @Update("UPDATE leave_balance SET used_days = GREATEST(used_days - #{days}, 0), version = version + 1 "
            + "WHERE id = #{id} AND version = #{version}")
    int refund(@Param("id") String id, @Param("days") BigDecimal days, @Param("version") int version);
}
