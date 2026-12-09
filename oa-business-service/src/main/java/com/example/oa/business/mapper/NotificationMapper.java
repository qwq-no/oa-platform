package com.example.oa.business.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.example.oa.business.pojo.entity.Notification;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface NotificationMapper extends BaseMapper<Notification> {

    /**
     * 某用户是否已收到过某条带 targetInfo 标识的通知（B62 扫描幂等用）。
     * <p>
     * 定向通知在 {@code notification_user} 里留痕，因此按 user_id join 判定，不靠标题文本。
     */
    @Select("SELECT COUNT(*) FROM notification n "
            + "JOIN notification_user nu ON nu.notification_id = n.id "
            + "WHERE n.type = #{type} AND n.target_info = #{targetInfo} AND nu.user_id = #{userId}")
    int countTargetedByInfo(@Param("type") String type,
                            @Param("targetInfo") String targetInfo,
                            @Param("userId") String userId);
}
