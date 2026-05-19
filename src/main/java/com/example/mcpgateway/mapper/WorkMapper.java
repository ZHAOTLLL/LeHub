package com.example.mcpgateway.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.example.mcpgateway.entity.Work;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface WorkMapper extends BaseMapper<Work> {

    @Update("""
            UPDATE work
            SET like_count = #{likeCount},
                favorite_count = #{favoriteCount},
                comment_count = #{commentCount},
                share_count = #{shareCount},
                update_time = NOW()
            WHERE id = #{workId} AND deleted = 0
            """)
    int updateInteractionCounters(@Param("workId") Long workId,
                                  @Param("likeCount") Integer likeCount,
                                  @Param("favoriteCount") Integer favoriteCount,
                                  @Param("commentCount") Integer commentCount,
                                  @Param("shareCount") Integer shareCount);

    @Update("""
            UPDATE work
            SET status = #{status},
                update_time = NOW()
            WHERE id = #{workId} AND deleted = 0
            """)
    int updateStatus(@Param("workId") Long workId, @Param("status") Integer status);

    @Update("""
            UPDATE work
            SET deleted = 1,
                update_time = NOW()
            WHERE id = #{workId} AND deleted = 0
            """)
    int softDeleteById(@Param("workId") Long workId);
}
