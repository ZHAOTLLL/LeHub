# 01. 认证、用户与 RBAC

## 模块目标

负责平台用户身份、登录态、用户资料、关注关系和管理员权限校验。

## 用户需求

- 用户可以注册账号。
- 用户可以用用户名和密码登录，拿到 Bearer Token。
- 用户可以退出登录，旧 Token 失效。
- 用户可以查看和修改自己的资料。
- 用户可以查看别人主页、作品、粉丝、关注列表。
- 用户可以关注和取消关注作者。
- 管理员接口必须后端强校验，不能只靠前端隐藏入口。

## 当前接口

- `POST /api/user/register`
- `POST /api/auth/login`
- `POST /api/auth/logout`
- `GET /api/auth/me`
- `GET /api/user/{id}`
- `GET /api/users/{id}`
- `PUT /api/users/me`
- `POST /api/users/{id}/follow`
- `DELETE /api/users/{id}/follow`
- `GET /api/users/{id}/works`
- `GET /api/users/{id}/followers`
- `GET /api/users/{id}/following`

## 主要代码

- `AuthController`
- `UserController`
- `UsersController`
- `AuthServiceImpl`
- `UserServiceImpl`
- `UserRelationServiceImpl`
- `JwtInterceptor`
- `AuthContext`
- `RbacService`
- `UserSeedConfig`

## 数据表

- `user`
- `user_role`
- `user_follow`

## 实现要点

### 注册

`UserServiceImpl#register` 使用 Redisson 用户名级锁防止重复提交。密码使用 BCrypt 加密后写入 `user` 表。

注册成功后可以发送 Kafka 用户注册事件。当前通过配置 `app.kafka.enabled` 控制是否发送。

### 登录

`AuthServiceImpl#login` 根据用户名查用户，使用 BCrypt 校验密码，通过 jjwt 签发 JWT。

返回结构包含：

- token
- 用户信息

### 退出登录

`AuthServiceImpl#logout` 将 Bearer Token 写入 Redis 黑名单：

```text
auth:token:blacklist:{token}
```

`JwtInterceptor` 每次解析 Token 前检查黑名单。

### 当前用户

`JwtInterceptor` 解析 JWT 后，把 `userId` 写入 request attribute。部分接口也兼容临时请求头 `userId`，方便开发调试。

### RBAC

`RbacService` 根据 `user_role` 查询用户角色。管理员接口调用：

```java
rbacService.requireRole(userId, "ADMIN")
```

`UserSeedConfig` 会种子化管理员用户和角色。

## AI 续写注意事项

- 新增管理员接口时，必须调用 `requireAdmin(userId)` 或 `RbacService#requireRole`。
- 新增需要登录的接口时，优先从 request attribute 获取 `userId`，不要只信任前端传参。
- 用户密码永远不能返回给前端。
- 用户资料缓存更新时，要同步清理 Redis。

## 后续任务

- 增加角色管理接口：给用户授予或移除 ADMIN。
- 增加权限码表：从简单角色升级到 `role -> permission`。
- 登录失败次数限制。
- Token 刷新机制。
- 用户状态封禁后 Token 立即失效。

