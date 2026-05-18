package com.example.mcpgateway.common.config;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.mcpgateway.entity.User;
import com.example.mcpgateway.entity.Work;
import com.example.mcpgateway.entity.WorkProject;
import com.example.mcpgateway.mapper.WorkMapper;
import com.example.mcpgateway.mapper.WorkProjectMapper;
import com.example.mcpgateway.mapper.UserMapper;
import com.example.mcpgateway.repository.WorkRepository;
import com.example.mcpgateway.service.HotRankService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;

@Slf4j
@Order(20)
@Component
@RequiredArgsConstructor
public class ElasticsearchSeedConfig implements ApplicationRunner {

    private final WorkRepository workRepository;
    private final UserMapper userMapper;
    private final WorkMapper workMapper;
    private final WorkProjectMapper workProjectMapper;
    private final HotRankService hotRankService;

    @Override
    public void run(ApplicationArguments args) {
        long count = workRepository.count();
        boolean shouldRefresh = count < 12;

        List<Work> seeds = List.of(
                work(10001L, "异步注册流水线",
                        "Spring Boot、Redis 分布式锁和 Kafka 串起来的用户注册链路，可观察、可扩展，适合拆成后端学习案例。",
                        "Spring Boot,Kafka,Redis,后端架构", "lin", 248, 42, 18, 2680,
                        "https://images.unsplash.com/photo-1558494949-ef010cbdcc31?auto=format&fit=crop&w=900&q=80"),
                work(10002L, "作品瀑布流探索",
                        "为代码作品设计的小红书式卡片流，保留技术细节，也让视觉足够轻盈，适合做作品系统首页。",
                        "前端,作品系统,交互设计,瀑布流", "mia", 189, 36, 12, 1960,
                        "https://images.unsplash.com/photo-1518005020951-eccb494ad742?auto=format&fit=crop&w=900&q=80"),
                work(10003L, "AI Agent 任务板",
                        "把 AI 推荐、任务编排和 Agent 执行状态拆成一个清晰工作台，方便后续接入真实模型能力。",
                        "AI Agent,效率工具,任务编排,推荐系统", "chen", 312, 78, 25, 3520,
                        "https://images.unsplash.com/photo-1677442136019-21780ecad995?auto=format&fit=crop&w=900&q=80"),
                work(10004L, "MinIO 图片工坊",
                        "上传、缩略图、对象存储路径约定，一次整理清楚文件系统的边界和前后端交互方式。",
                        "MinIO,文件系统,对象存储,后端架构", "ava", 156, 28, 9, 1320,
                        "https://images.unsplash.com/photo-1498050108023-c5249f4df085?auto=format&fit=crop&w=900&q=80"),
                work(10005L, "ES 搜索调试台",
                        "用清爽的输入反馈调试作品标题、正文和标签的全文检索效果，观察 match、term 和排序差异。",
                        "Elasticsearch,搜索,学习笔记,调试工具", "noah", 204, 51, 16, 2240,
                        "https://images.unsplash.com/photo-1551288049-bebda4e38f71?auto=format&fit=crop&w=900&q=80"),
                work(10006L, "并发实验记录",
                        "线程池、异步通知和任务状态的轻量记录，用真实业务场景理解 JUC、锁和异步执行。",
                        "JUC,Spring Boot,学习笔记,效率工具", "lin", 133, 19, 7, 980,
                        "https://images.unsplash.com/photo-1515879218367-8466d910aaa4?auto=format&fit=crop&w=900&q=80"),
                work(10007L, "Kafka 消费补偿台",
                        "围绕消息失败、重试、死信队列和人工补偿设计的运维页面，让异步链路更容易解释。",
                        "Kafka,后端架构,消息队列,监控", "lin", 221, 45, 14, 2410,
                        "https://images.unsplash.com/photo-1516321318423-f06f85e504b3?auto=format&fit=crop&w=900&q=80"),
                work(10008L, "Redis 热榜实验室",
                        "用 ZSet 构建作品热榜，组合点赞、浏览和收藏权重，并给前端提供稳定排序结果。",
                        "Redis,热榜,作品系统,后端架构", "noah", 276, 63, 20, 3105,
                        "https://images.unsplash.com/photo-1531297484001-80022131f5a1?auto=format&fit=crop&w=900&q=80"),
                work(10009L, "Token 秒杀动效稿",
                        "为 Token 秒杀活动做的交互动效原型，包含倒计时、库存变化、排队状态和成功反馈。",
                        "Token 秒杀,前端,交互设计,Redis", "mia", 198, 47, 13, 1750,
                        "https://images.unsplash.com/photo-1639762681057-408e52192e55?auto=format&fit=crop&w=900&q=80"),
                work(10010L, "管理员监控大屏",
                        "把 MySQL、Redis、Kafka、接口趋势和待审核作品放进一个管理端视图，适合演示系统完整度。",
                        "管理员,监控,Kafka,Redis,MySQL", "ava", 167, 39, 11, 1490,
                        "https://images.unsplash.com/photo-1460925895917-afdab827c52f?auto=format&fit=crop&w=900&q=80"),
                work(10011L, "AI 标签生成器",
                        "根据标题和正文生成候选标签，并解释为什么推荐这些标签，后续可以接 OpenAI 或本地模型。",
                        "AI Agent,标签,搜索,推荐系统", "chen", 284, 70, 22, 2890,
                        "https://images.unsplash.com/photo-1620712943543-bcc4688e7485?auto=format&fit=crop&w=900&q=80"),
                work(10012L, "发布页体验打磨",
                        "完善封面上传、标签输入、预览卡片和发布状态，让创作者从空白到发布的路径更顺。",
                        "前端,作品系统,发布工具,交互设计", "mia", 145, 31, 8, 1180,
                        "https://images.unsplash.com/photo-1497366754035-f200968a6e72?auto=format&fit=crop&w=900&q=80"),
                work(10101L, "LeStok 股票研究 Copilot",
                        "Python FastAPI、LangGraph Agent 和 React 组成的股票研究全栈 Demo，包含研究问答、持仓、筛选和系统状态。",
                        "FastAPI,AI Agent,React,全栈项目", "chen", 438, 96, 31, 4620,
                        "https://images.unsplash.com/photo-1642790106117-e829e14a795f?auto=format&fit=crop&w=900&q=80"),
                work(10102L, "Groundnet 游戏服务器 Demo",
                        "C++17、Lua、WebSocket 和 Protobuf 实现的轻量游戏服务器框架，前端可直接进入骗子酒馆和成语接龙体验页。",
                        "C++,Lua,WebSocket,游戏服务器", "lin", 392, 82, 27, 4210,
                        "https://images.unsplash.com/photo-1511512578047-dfb367046420?auto=format&fit=crop&w=900&q=80"),
                work(10103L, "Raft 大战场档案账本",
                        "C++ Raft + KV 分布式存储学习项目，扩展了 HTTP 账本桥和沙盘地图，适合展示共识、存储与前端联调。",
                        "C++,Raft,KV存储,分布式系统", "noah", 416, 88, 29, 4470,
                        "https://images.unsplash.com/photo-1516321497487-e288fb19713f?auto=format&fit=crop&w=900&q=80")
        );

        try {
            cleanupPerfWorks();
            workRepository.saveAll(seeds);
            seeds.forEach(seed -> hotRankService.syncWork(seed.getId()));
        } catch (Exception e) {
            log.warn("ES作品种子写入失败，应用继续启动。请检查Elasticsearch健康状态或磁盘水位。", e);
        }
        upsertSeedProjects();
        log.info("{}ES作品种子数据:{}条，项目种子:3条", shouldRefresh ? "已写入" : "已刷新", seeds.size());
    }

    private void cleanupPerfWorks() {
        List<Work> perfWorks = workMapper.selectList(new LambdaQueryWrapper<Work>()
                .likeRight(Work::getTitle, "压测作品")
                .eq(Work::getDeleted, 0));
        if (perfWorks.isEmpty()) {
            return;
        }
        for (Work work : perfWorks) {
            work.setDeleted(1);
            workMapper.updateById(work);
            try {
                workRepository.deleteById(work.getId());
            } catch (Exception e) {
                log.debug("压测作品ES删除失败，应用继续启动，workId={}", work.getId(), e);
            }
            hotRankService.removeWork(work.getId());
        }
        log.info("已隐藏压测作品{}条，首页恢复展示正常示例", perfWorks.size());
    }

    private Work work(Long id, String title, String content, String tags, String username,
                      int likes, int favorites, int comments, int views, String coverUrl) {
        User user = findSeedUser(username);
        Work work = new Work();
        work.setId(id);
        work.setUserId(user.getId());
        work.setUsername(user.getUsername());
        work.setNickname(user.getNickname());
        work.setAvatar(user.getAvatar());
        work.setTitle(title);
        work.setContent(content);
        work.setTags(tags);
        work.setCoverUrl(coverUrl);
        work.setLikeCount(likes);
        work.setFavoriteCount(favorites);
        work.setCommentCount(comments);
        work.setViewCount(views);
        work.setShareCount(Math.max(1, likes / 12));
        work.setStatus(1);
        work.setDeleted(0);
        work.setCreateBy(1L);
        work.setUpdateBy(1L);
        long ageHours = id >= 10100L ? 10120L - id : 10012L - id;
        work.setCreateTime(LocalDateTime.now().minusHours(Math.max(1L, ageHours)));
        work.setUpdateTime(LocalDateTime.now().minusHours(Math.max(1L, ageHours)));
        Work dbWork = workMapper.selectById(id);
        if (dbWork == null) {
            workMapper.insert(work);
        }
        return work;
    }

    private void upsertSeedProjects() {
        upsertSeedProject(10101L, "lestok", "LeStok 股票研究 Copilot", "FASTAPI_FULLSTACK",
                "LeStok/frontend/dist", "index.html",
                "/api/seed-projects/LeStok/frontend/dist/index.html",
                "cd backend && uvicorn app.main:app --host 0.0.0.0 --port ${PORT}",
                "cd frontend && npm install && npm run dev -- --host 0.0.0.0 --port ${PORT}", 8000, 5173);
        upsertSeedProject(10102L, "groundnet", "Groundnet 游戏服务器 Demo", "CPP_FULLSTACK",
                "MyGame-main/web", "index.html",
                "/api/seed-projects/MyGame-main/web/index.html",
                "cmake -S . -B build && cmake --build build -j2 && ./build/groundnet lua web",
                null, 8765, null);
        upsertSeedProject(10103L, "raft-battlefield-ledger", "Raft 大战场档案账本", "CPP_FULLSTACK",
                "MyGameKvDev/frontend", "index.html",
                "/api/seed-projects/MyGameKvDev/frontend/index.html",
                "cmake -S . -B build && cmake --build build -j2 && ./bin/archive_http_bridge -s frontend/index.html",
                null, 8765, null);
    }

    private void upsertSeedProject(Long workId, String projectKey, String projectName, String runtimeType,
                                   String storagePath, String entryPath, String previewUrl,
                                   String backendCommand, String frontendCommand,
                                   Integer backendPort, Integer frontendPort) {
        WorkProject project = workProjectMapper.selectOne(new LambdaQueryWrapper<WorkProject>()
                .eq(WorkProject::getWorkId, workId)
                .eq(WorkProject::getDeleted, 0));
        if (project == null) {
            project = new WorkProject();
            project.setWorkId(workId);
            project.setProjectKey(projectKey);
            project.setCreateBy(1L);
        }
        project.setProjectName(projectName);
        project.setSourceType("SEED");
        project.setRuntimeType(runtimeType);
        project.setStoragePath("classpath:/vibecoding-seed-works/" + storagePath);
        project.setEntryPath(entryPath);
        project.setPreviewUrl(previewUrl);
        project.setOpenUrl(previewUrl);
        project.setBackendCommand(backendCommand);
        project.setFrontendCommand(frontendCommand);
        project.setBackendPort(backendPort);
        project.setFrontendPort(frontendPort);
        project.setStatus("READY");
        project.setDeleted(0);
        if (project.getId() == null) {
            workProjectMapper.insert(project);
        } else {
            workProjectMapper.updateById(project);
        }
    }

    private User findSeedUser(String username) {
        User user = userMapper.selectOne(new LambdaQueryWrapper<User>()
                .eq(User::getUsername, username)
                .eq(User::getDeleted, 0));
        if (user == null) {
            throw new IllegalStateException("默认用户不存在: " + username);
        }
        return user;
    }
}
