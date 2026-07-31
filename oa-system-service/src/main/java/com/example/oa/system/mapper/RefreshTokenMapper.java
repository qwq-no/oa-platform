package com.example.oa.system.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.example.oa.system.pojo.entity.SysRefreshToken;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface RefreshTokenMapper extends BaseMapper<SysRefreshToken> {
    SysRefreshToken selectByTokenHash(@Param("tokenHash") String tokenHash);
    SysRefreshToken selectByTokenHashForUpdate(@Param("tokenHash") String tokenHash);
    int revokeAllByUserId(@Param("userId") String userId, @Param("revokedAt") String revokedAt);
}
