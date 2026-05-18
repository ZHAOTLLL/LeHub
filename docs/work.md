🎯 一、核心项目目标
要开发一个 类似小红书的 Vibe Coding 作品发布交流网站，同时通过这个项目系统学习后端技术栈。
核心功能需求
表格
模块	功能
用户系统	注册、登录、个人资料、关注 / 粉丝
作品系统	作品发布、作品列表、作品详情、全文检索
互动系统	点赞、评论、收藏、分享
文件系统	图片上传、文件存储、缩略图生成
AI 功能	后续扩展智能推荐、AI Agent 功能
学习目标
✅ SpringBoot 框架完整使用
✅ Redis/Redisson 缓存与分布式锁
✅ Kafka 消息队列异步解耦
✅ Elasticsearch 全文检索
✅ MinIO 对象存储
✅ JUC 并发编程实战
✅ 前端用 vibecoding 自动生成，后端手动写业务代码
🚀 二、为什么切换到 Spring Boot 3.2.5 + JDK17？
之前用 Spring Boot 4.0.6 + JDK21 遇到了太多兼容性问题：
太多 API 刚出来就被弃用，各种警告
很多第三方依赖还没适配 4.0 版本
Redis 序列化 API 频繁变动，各种找不到方法
生态还不够完善，容易踩坑
而 Spring Boot 3.2.5 + JDK17 是目前最稳定的 LTS 版本：
✅ 所有中间件都完美支持
✅ 所有第三方依赖都兼容
✅ 没有乱七八糟的弃用警告
✅ 生态最完善，遇到问题网上都有解决方案
✅ 性能足够，完全满足你的需求
🛠 三、最终稳定技术栈
表格
技术	版本	作用
Spring Boot	3.2.5	后端框架（LTS 稳定版）
JDK	17	运行环境（LTS 稳定版）
MySQL	8.0	关系型数据库
MyBatis-Plus	3.5.7	ORM 框架
Redis	7.2	缓存系统
Redisson	3.37.0	Redis 客户端，分布式锁
Kafka	3.6	消息队列
Elasticsearch	8.13.0	全文检索
MinIO	latest	对象存储
Spring AI	1.0.3	AI 框架
JUC 线程池	自定义	异步任务
Hutool	5.8.29	工具类
FastJSON2	2.0.52	JSON 序列化
Lombok	最新	简化代码



admin / 密码 123456，管理员用户
lin / 密码 123456
mia / 密码 123456
chen / 密码 123456
ava / 密码 123456
noah / 密码 123456