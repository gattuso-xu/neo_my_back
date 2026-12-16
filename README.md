# 黑马点评 Plus —— 本地生活服务平台

一个以 Redis 为核心的本地生活业务系统，覆盖商户浏览、优惠券秒杀、达人探店、关注推荐、签到统计等场景。本项目基于开源工程 `hmdp-plus` 二次开发，我在其基础上完成了本地容器化落地、若干接口补齐与前端缺陷修复，并逐项验证了 Redis 各数据结构在业务中的实际用法。

后端 SpringBoot 3.5.4 + JDK 17 多模块，前端 Vue3 + Vite + Element Plus，中间件 MySQL / Redis / Kafka / ShardingSphere 全部以 Docker 编排。

## 技术栈

| 层次 | 选型 |
|---|---|
| 后端框架 | SpringBoot 3.5.4、MyBatis-Plus、JDK 17 |
| 存储 | MySQL 8.0（ShardingSphere 分库分表，hmdp_0 / hmdp_1） |
| 缓存 | Redis 7（String / Hash / List / Set / ZSet / GEO / BitMap） |
| 消息 | Kafka 3.9.1（KRaft 模式，无 ZooKeeper） |
| 分布式锁 | Redisson |
| 前端 | Vue3、Vite 6、Element Plus、Axios |

## 业务功能

商户与探店部分：商户分类、商户详情、按距离检索附近商户、笔记发布与图片上传、笔记详情、点赞与点赞排行榜、笔记评论。

交易部分：优惠券列表、秒杀券下单、订单查询、库存与一人一单控制。

社交部分：关注与取关、共同关注、关注推送（收件箱）、我的关注与粉丝列表。

用户部分：手机号验证码登录、登录态续期、每日签到与连续签到天数统计。

## 我的改动

环境与工程：编写 `docker-compose.yml` 把 MySQL(3307)、Redis(6380)、Kafka(9092) 一次性拉起；清洗原仓库 `sql` 目录的 mysqldump 脚本（`ERROR 1231` 报错）放入 `docker-init/`；把数据源端口与 Redis 端口从默认值错开，使原版项目与本项目可同时运行；后端端口改为 8085 并绑定 `127.0.0.1`。

后端补齐：`FollowController` 原来没有关注列表与粉丝列表接口，前端只能显示写死的「关注(0)」，新增 `GET /follow/{id}` 与 `GET /follow/fans/{id}` 及对应 service 实现；新增 `ShopGeoDataInit`，启动时把商户经纬度批量写入 `shop:geo:{typeId}`，解决附近商户查询为空的问题；修正图片上传目录指向前端静态资源目录，使上传后的图片可直接渲染。

前端修复：关注推送标签页原来错误地请求热榜接口（返回数组，代码却按 `{list}` 解构，异常被 catch 吞掉，表现为「没有分页」），改为请求 `/blog/of/follow` 并传入 `lastId/offset` 游标；首页热榜分页漏传 `current` 导致重复追加第一页，改为传参并按笔记 id 去重；头像与笔记封面路径缺少 `/src/assets` 前缀导致破图，统一用 `fileUrl()` 拼接，并把整张卡片绑定为跳转；个人主页标签栏因老版 element.css 缺少 `.el-tabs` 弹性布局而跑到底部，用 `order` 重排并调整导航内边距；发布笔记页的返回、上传、删除图标原先使用项目里不存在的 iconfont 类名，替换为 Element Plus 图标组件；店铺详情页星级改用 `score/10` 绑定，距离数值右对齐。

## 关键实现说明

登录态：验证码登录后生成随机 token 存入 Redis Hash，有效期 30 分钟，拦截器每次请求刷新 TTL 并把用户信息写入 `ThreadLocal`，避免 Session 在多实例下不共享。

缓存：`CacheClient` 提供四种读法对照实现——`queryWithPassThrough`（缓存空值防穿透）、`queryWithMutex`（互斥锁重建防击穿）、`queryWithLogicalExpire`（逻辑过期 + 异步重建）、以及直查。商户缓存 key 为 `cache:shop:{id}`，TTL 30 分钟，写操作先更新数据库再删除缓存。

秒杀：Lua 脚本在 Redis 内原子完成「库存判断 + 一人一单判断 + 扣减 + 写订单标记」，脚本返回 0/1/2 区分成功、库存不足、重复下单；扣减成功后投递 Kafka 消息，由消费者落库创建订单，把同步写库从请求链路里摘出去。

附近商户：商户坐标写入 GEO，按类型分 key（`shop:geo:1`、`shop:geo:2`），查询时以圆心 + 半径做 `GEOSEARCH`，再按距离升序回填商户信息。

签到：每人每月一个 BitMap key（`sign:{userId}:{yyyyMM}`），`SETBIT` 标记当天，统计连续签到用 `BITFIELD GET u{day}` 取本月签到位图，再从低位向高位循环找连续 1 的个数。

关注与推送：关注关系存 Set（`follows:{userId}`），共同关注即两个 Set 求交集；发布笔记时查出作者粉丝，把笔记 id 以时间戳为 score 写入每个粉丝的收件箱 ZSet（`feed:{userId}`），读取时用 `ZREVRANGEBYSCORE` 配合 `lastId + offset` 做游标分页，避免传统 `LIMIT offset` 在数据变动时的重复与漏读。

点赞排行榜：`blog:liked:{blogId}` 用 ZSet 记录点赞用户与时间，按 score 取前若干名作为排行榜，同时用 `ZSCORE` 判断当前用户是否已点赞。

## 目录结构

```
hmdp-plus
├── hmdp-core-service          # 业务主模块（controller / service / mapper / 配置）
├── hmdp-common                # 通用返回体、异常、常量、工具
├── hmdp-redis-tool-framework  # Redis 客户端封装（缓存读写、逻辑过期、限流）
├── hmdp-redisson-framework    # 分布式锁、延迟队列封装
├── hmdp-mq-framework          # Kafka 生产与消费封装
├── hmdp-sharding              # 分库分表配置与全局 ID
├── hmdp-id-generator-framework# 全局 ID 生成
├── hmdp-parameter             # 参数校验
├── hmdp-vue3                  # 前端工程
├── docker-compose.yml         # MySQL / Redis / Kafka 编排
└── docker-init                # 容器首次启动执行的初始化 SQL
```

## 快速启动

```powershell
# 1. 中间件
docker compose up -d
docker compose ps            # 等 plus-mysql 变为 healthy

# 2. 后端（需 JDK 17）
mvn -DskipTests install
java -jar hmdp-core-service/target/hmdp-core-service-0.0.1-SNAPSHOT.jar

# 3. 前端（需 Node 18+）
cd hmdp-vue3
npm install
npm run dev                  # http://localhost:5173
```

默认端口：后端 8085、前端 5173、MySQL 3307、Redis 6380、Kafka 9092。数据库账号 `root/root`，仅供本地开发使用。更细的环境说明与排错记录见 `启动说明.md`。

## 已知限制

UV 统计（HyperLogLog）尚未接入；关注推送只对发布时刻已有的粉丝投递，后关注的用户看不到历史笔记；图片存本地磁盘，未接对象存储；秒杀链路的对账补偿只做了记录，定时校验任务未完成。

## 说明

原始工程为开源项目 `hmdp-plus`，本仓库是个人学习实践版本，改动集中在环境落地、接口补齐与前端问题修复，用于梳理 Redis 在真实业务中的使用方式。
