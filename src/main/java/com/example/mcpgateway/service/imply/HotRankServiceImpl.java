package com.example.mcpgateway.service.imply;

import cn.hutool.core.bean.BeanUtil;
import com.example.mcpgateway.dto.WorkVO;
import com.example.mcpgateway.entity.User;
import com.example.mcpgateway.entity.Work;
import com.example.mcpgateway.mapper.UserMapper;
import com.example.mcpgateway.mapper.WorkMapper;
import com.example.mcpgateway.service.HotRankService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class HotRankServiceImpl implements HotRankService {

    public static final String HOT_RANK_KEY = "work:hot:rank";

    private final RedisTemplate<String, Object> redisTemplate;
    private final WorkMapper workMapper;
    private final UserMapper userMapper;

    @Override
    public void syncWork(Long workId) {
        Work work = workMapper.selectById(workId);
        if (!isVisible(work)) {
            removeWork(workId);
            return;
        }
        redisTemplate.opsForZSet().add(HOT_RANK_KEY, workId, score(work));
    }

    @Override
    public void removeWork(Long workId) {
        redisTemplate.opsForZSet().remove(HOT_RANK_KEY, workId);
    }

    @Override
    public List<WorkVO> topWorks(Long userId, int page, int size) {
        long start = (long) Math.max(page - 1, 0) * Math.max(size, 1);
        long end = start + Math.max(size, 1) - 1;
        Set<Object> ids = redisTemplate.opsForZSet().reverseRange(HOT_RANK_KEY, start, end);
        List<WorkVO> result = new ArrayList<>();
        if (ids == null || ids.isEmpty()) {
            return result;
        }
        for (Object idObj : ids) {
            Long workId = Long.parseLong(idObj.toString());
            Work work = workMapper.selectById(workId);
            if (!isVisible(work)) {
                removeWork(workId);
                continue;
            }
            result.add(toVo(work, userId));
        }
        return result;
    }

    private double score(Work work) {
        int likes = safe(work.getLikeCount());
        int favorites = safe(work.getFavoriteCount());
        int comments = safe(work.getCommentCount());
        int views = safe(work.getViewCount());
        int shares = safe(work.getShareCount());
        return likes * 5.0 + favorites * 4.0 + comments * 3.0 + shares * 6.0 + Math.log10(views + 1) * 2.0;
    }

    private WorkVO toVo(Work work, Long userId) {
        WorkVO vo = new WorkVO();
        BeanUtil.copyProperties(work, vo);
        User user = userMapper.selectById(work.getUserId());
        if (user != null) {
            vo.setUsername(user.getUsername());
            vo.setNickname(user.getNickname());
            vo.setAvatar(user.getAvatar());
        }
        if (userId != null) {
            vo.setIsLiked(Boolean.TRUE.equals(redisTemplate.opsForSet().isMember("work:like:" + work.getId(), userId)));
            vo.setIsFavorited(Boolean.TRUE.equals(redisTemplate.opsForSet().isMember("work:favorite:" + work.getId(), userId)));
        }
        return vo;
    }

    private int safe(Integer value) {
        return value == null ? 0 : value;
    }

    private boolean isVisible(Work work) {
        return work != null
                && Integer.valueOf(0).equals(work.getDeleted())
                && Integer.valueOf(1).equals(work.getStatus())
                && (work.getTitle() == null || !work.getTitle().startsWith("压测作品"));
    }
}
