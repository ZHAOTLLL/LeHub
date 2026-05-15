package com.example.mcpgateway.service.imply;

import cn.hutool.core.bean.BeanUtil;
import com.example.mcpgateway.common.event.DomainEventPublisher;
import com.example.mcpgateway.dto.WorkPublishDTO;
import com.example.mcpgateway.dto.WorkQueryDTO;
import com.example.mcpgateway.dto.WorkVO;
import com.example.mcpgateway.entity.User;
import com.example.mcpgateway.entity.Work;
import com.example.mcpgateway.entity.WorkProject;
import com.example.mcpgateway.mapper.UserMapper;
import com.example.mcpgateway.mapper.WorkMapper;
import com.example.mcpgateway.mapper.WorkProjectMapper;
import com.example.mcpgateway.repository.WorkRepository;
import com.example.mcpgateway.service.HotRankService;
import com.example.mcpgateway.service.WorkService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class WorkServiceImpl implements WorkService {

    private final WorkMapper workMapper;
    private final UserMapper userMapper;
    private final WorkProjectMapper workProjectMapper;
    private final WorkRepository workRepository;
    private final RedissonClient redissonClient;
    private final RedisTemplate<String, Object> redisTemplate;
    private final DomainEventPublisher domainEventPublisher;
    private final HotRankService hotRankService;

    @Value("${app.kafka.enabled:false}")
    private boolean kafkaEnabled;

    private static final String WORK_CACHE_PREFIX = "work:info:";
    private static final String LIKE_SET_PREFIX = "work:like:";
    private static final String FAVORITE_SET_PREFIX = "work:favorite:";
    private static final String TOPIC_WORK_PUBLISH = "work-publish-topic";

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Work publish(Long userId, WorkPublishDTO dto) {
        String lockKey = "lock:user:publish:" + userId;
        RLock lock = redissonClient.getLock(lockKey);

        try {
            lock.lock(3, TimeUnit.SECONDS);

            Work work = new Work();
            work.setUserId(userId);
            work.setTitle(dto.getTitle());
            work.setContent(dto.getContent());
            work.setCoverUrl(dto.getCoverUrl());
            work.setTags(dto.getTags());
            work.setLikeCount(0);
            work.setFavoriteCount(0);
            work.setCommentCount(0);
            work.setViewCount(0);
            work.setShareCount(0);
            work.setStatus(1); // 直接发布

            workMapper.insert(work);
            enrichAuthor(work);

            // 更新用户作品数
            User user = userMapper.selectById(userId);
            user.setWorkCount(user.getWorkCount() + 1);
            userMapper.updateById(user);

            domainEventPublisher.saveOutbox(
                    "WORK_PUBLISHED",
                    "WORK",
                    work.getId(),
                    TOPIC_WORK_PUBLISH,
                    "work-publish-" + work.getId(),
                    Map.of("workId", work.getId(), "userId", userId)
            );
            syncPublishedWork(work.getId());

            return work;

        } finally {
            if (lock.isHeldByCurrentThread()) {
                lock.unlock();
            }
        }
    }

    @Override
    public void syncPublishedWork(Long workId) {
        Work work = workMapper.selectById(workId);
        if (work == null || !Integer.valueOf(0).equals(work.getDeleted())) {
            return;
        }
        enrichAuthor(work);
        workRepository.save(work);
        hotRankService.syncWork(workId);
    }

    @Override
    public WorkVO getWorkById(Long userId, Long workId) {
        // 先查缓存
        String cacheKey = WORK_CACHE_PREFIX + workId;
        Work cacheWork = (Work) redisTemplate.opsForValue().get(cacheKey);
        Work work;

        if (cacheWork != null) {
            work = cacheWork;
        } else {
            work = workRepository.findById(workId).orElse(null);
            if (work != null && isVisible(work)) {
                redisTemplate.opsForValue().set(cacheKey, work, 1, TimeUnit.HOURS);
            }
        }

        if (work == null || !isVisible(work)) {
            throw new RuntimeException("作品不存在");
        }

        // 异步增加浏览量
        incrementViewCount(workId);

        // 组装VO
        WorkVO vo = toWorkVO(work, userId);

        return vo;
    }

    @Override
    public Page<WorkVO> listWorks(Long userId, WorkQueryDTO dto) {
        int page = Math.max(dto.getPage() - 1, 0);
        int size = Math.max(dto.getSize(), 1);
        PageRequest pageRequest = PageRequest.of(page, size, resolveSort(dto.getSort()));

        Page<Work> workPage;

        if (dto.getKeyword() != null && !dto.getKeyword().isBlank()) {
            workPage = workRepository.searchByKeyword(dto.getKeyword().trim(), pageRequest);
        } else if (dto.getTag() != null && !dto.getTag().isBlank()) {
            workPage = workRepository.searchByTag(dto.getTag().trim(), pageRequest);
        } else if (dto.getUserId() != null) {
            workPage = workRepository.findByUserIdAndStatusAndDeleted(dto.getUserId(), 1, 0, pageRequest);
        } else if ("hot".equals(dto.getSort())) {
            List<WorkVO> hot = hotRankService.topWorks(userId, dto.getPage(), dto.getSize());
            return new PageImpl<>(hot, pageRequest, hot.size());
        } else {
            workPage = workRepository.findByStatusAndDeleted(1, 0, pageRequest);
        }

        List<WorkVO> vos = workPage.getContent().stream()
                .filter(this::isVisible)
                .map(work -> toWorkVO(work, userId))
                .collect(Collectors.toList());

        return new PageImpl<>(vos, workPage.getPageable(), workPage.getTotalElements());
    }

    private WorkVO toWorkVO(Work work, Long userId) {
        WorkVO vo = new WorkVO();
        BeanUtil.copyProperties(work, vo);

        if (work.getUsername() != null || work.getNickname() != null || work.getAvatar() != null) {
            vo.setUsername(work.getUsername());
            vo.setNickname(work.getNickname());
            vo.setAvatar(work.getAvatar());
        } else {
            User user = userMapper.selectById(work.getUserId());
            if (user != null) {
                vo.setUsername(user.getUsername());
                vo.setNickname(user.getNickname());
                vo.setAvatar(user.getAvatar());
            }
        }

        // 查询是否点赞/收藏
        if (userId != null) {
            String likeKey = LIKE_SET_PREFIX + work.getId();
            Boolean isLiked = redisTemplate.opsForSet().isMember(likeKey, userId);
            vo.setIsLiked(Boolean.TRUE.equals(isLiked));

            String favoriteKey = FAVORITE_SET_PREFIX + work.getId();
            Boolean isFavorited = redisTemplate.opsForSet().isMember(favoriteKey, userId);
            vo.setIsFavorited(Boolean.TRUE.equals(isFavorited));
        }

        WorkProject project = workProjectMapper.selectOne(new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<WorkProject>()
                .eq(WorkProject::getWorkId, work.getId())
                .eq(WorkProject::getDeleted, 0)
                .last("LIMIT 1"));
        if (project != null) {
            vo.setPreviewUrl(project.getPreviewUrl());
            vo.setOpenUrl(project.getOpenUrl());
            vo.setRuntimeType(project.getRuntimeType());
        }

        return vo;
    }

    @Override
    public Work updateWork(Long userId, Long workId, WorkPublishDTO dto) {
        Work work = workRepository.findById(workId).orElse(null);
        if (work == null || !isVisible(work)) {
            throw new RuntimeException("作品不存在");
        }
        if (!work.getUserId().equals(userId)) {
            throw new RuntimeException("没有权限修改");
        }

        work.setTitle(dto.getTitle());
        work.setContent(dto.getContent());
        if (dto.getCoverUrl() != null && !dto.getCoverUrl().isBlank()) {
            work.setCoverUrl(dto.getCoverUrl());
        }
        work.setTags(dto.getTags());

        Work dbWork = workMapper.selectById(workId);
        if (dbWork != null && dbWork.getDeleted() == 0) {
            dbWork.setTitle(work.getTitle());
            dbWork.setContent(work.getContent());
            dbWork.setCoverUrl(work.getCoverUrl());
            dbWork.setTags(work.getTags());
            workMapper.updateById(dbWork);
        }

        // 更新ES
        syncPublishedWork(workId);

        // 清除缓存
        redisTemplate.delete(WORK_CACHE_PREFIX + workId);

        return work;
    }

    @Override
    public void deleteWork(Long userId, Long workId) {
        Work work = workRepository.findById(workId).orElse(null);
        if (work == null || !isVisible(work)) {
            throw new RuntimeException("作品不存在");
        }
        if (!work.getUserId().equals(userId)) {
            throw new RuntimeException("没有权限删除");
        }

        work.setDeleted(1);
        Work dbWork = workMapper.selectById(workId);
        if (dbWork != null && dbWork.getDeleted() == 0) {
            dbWork.setDeleted(1);
            workMapper.updateById(dbWork);
        }

        // 删除ES
        workRepository.deleteById(workId);
        hotRankService.removeWork(workId);

        // 清除缓存
        redisTemplate.delete(WORK_CACHE_PREFIX + workId);

        // 更新用户作品数
        User user = userMapper.selectById(userId);
        if (user != null) {
            user.setWorkCount(Math.max(0, user.getWorkCount() - 1));
            userMapper.updateById(user);
        }
    }

    @Override
    public void incrementViewCount(Long workId) {
        String viewKey = "work:view:" + workId;
        redisTemplate.opsForValue().increment(viewKey);

        // 异步同步到数据库
        syncViewCountToDbAsync(workId);
    }

    @Async("taskExecutor")
    public void syncViewCountToDbAsync(Long workId) {
        try {
            String viewKey = "work:view:" + workId;
            Object countObj = redisTemplate.opsForValue().get(viewKey);
            if (countObj != null) {
                Long count = Long.parseLong(countObj.toString());
                if (count > 0) {
                    Work work = workMapper.selectById(workId);
                    if (work != null) {
                        work.setViewCount(work.getViewCount() + count.intValue());
                        workMapper.updateById(work);
                        syncPublishedWork(workId);
                        redisTemplate.delete(viewKey);
                    }
                }
            }
        } catch (Exception e) {
            log.error("同步浏览量失败", e);
        }
    }

    @Async("taskExecutor")
    public void updateHotRankAsync(Work work) {
        try {
            log.info("异步更新热榜，作品ID:{}", work.getId());
            hotRankService.syncWork(work.getId());
        } catch (Exception e) {
            log.error("更新热榜失败", e);
        }
    }

    private Sort resolveSort(String sort) {
        if ("hot".equals(sort)) {
            return Sort.by(Sort.Direction.DESC, "likeCount")
                    .and(Sort.by(Sort.Direction.DESC, "viewCount"));
        }
        return Sort.by(Sort.Direction.DESC, "createTime");
    }

    private boolean isVisible(Work work) {
        return work != null
                && Integer.valueOf(1).equals(work.getStatus())
                && Integer.valueOf(0).equals(work.getDeleted());
    }

    private void enrichAuthor(Work work) {
        User user = userMapper.selectById(work.getUserId());
        if (user != null) {
            work.setUsername(user.getUsername());
            work.setNickname(user.getNickname());
            work.setAvatar(user.getAvatar());
        }
    }
}
