package com.example.mcpgateway.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.example.mcpgateway.entity.UserFollow;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Delete;

@Mapper
public interface UserFollowMapper extends BaseMapper<UserFollow> {
    @Delete("DELETE FROM user_follow WHERE id = #{id}")
    int physicalDeleteById(@Param("id") Long id);
}
