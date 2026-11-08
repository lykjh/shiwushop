# shiwushop · 拾物商城

Java 21、Spring Boot 4.1.1、MyBatis-Plus、MySQL 8 构建的模块化商城后端。Redis 承载会话、风控与缓存；OpenSearch 提供商品发现与搜索；RocketMQ 承载物流定时消息。本仓库不包含前端。

当前分支为开发快照。2026-11-08 发布前检查发现 `LocalSimulationGateway` 跨域引用交易 Mapper、形成业务域循环，两项架构测试尚未通过；完整真实依赖回归尚未完成。本次代码归档不代表生产验收通过。

**当前新订单默认使用模拟支付。** 用户明确确认后，后端按数据库订单金额完成支付事务，持久化订单、支付记录、审计及适用的会员奖励；模拟退款同样写入既有退款与账本流程。响应渠道为 `LOCAL_SIMULATION`，不扣收或退还真实资金。保留的支付宝 SDK 不是当前默认收款通道，历史支付宝交易禁止直接用模拟渠道结清。

## 功能与边界

- 账号与资料：账号密码、手机验证码登录，密码重置，Session/CSRF，昵称头像、地址、管理员账号状态和会话管理。邮箱仅为普通资料字段。
- 商家与商品：店铺资料、资质申请审核、员工授权、商品/SKU、上架审核、库存流水、分类品牌、评价及媒体用途隔离。
- 交易与售后：购物车、报价与结算、取消订单、多包裹发货/收货、运单更正、售后退款和超时平台待办。
- 会员与营销：成长和积分账本、等级会员价、优惠券、活动库存、拼团、秒杀、砍价及积分商品。功能需明确启用；会员入账起算时间必须固定。
- 人工结算与对账：结算明细、人工付款凭据登记、渠道账单留存及差异处理。系统登记人工结算，不自动转账给商家；真实物流轨迹及完整渠道日账单解析未包含在当前交付中。

模拟支付不需要额外开关或支付宝密钥，但仍要求本人登录、CSRF、有效订单和显式确认；创建支付单、打开收银页、查询状态都不会自动付款。

## 项目结构

| 模块 | 职责 |
| --- | --- |
| `shiwushop-common` | 公共结果、异常、权限契约、隐私加密和日志基础 |
| `shiwushop-core` | 业务服务、状态及持久化，不依赖 Servlet/Web 入口 |
| `shiwushop-search` | OpenSearch 查询、游标和搜索 outbox 消费 |
| `shiwushop-app` | Spring Boot 启动、HTTP、安全与 Session、渠道适配和测试宿主 |

数据库使用 [Flyway V1—V42](shiwushop-core/src/main/resources/db/migration)；[建库脚本](deploy/sql/create_database.sql)只创建空库，不导入用户或商品数据。已执行的迁移不得修改或重编号。

## 构建与启动

需要 JDK 21、Maven、MySQL、Redis；运行物流功能还需要通过预检的 RocketMQ。部署示例见 [deploy/app.yml](deploy/app.yml)，反向代理示例见 [deploy/nginx/shiwushop.conf](deploy/nginx/shiwushop.conf)。

```powershell
mvn -B -DskipTests package
```

`-DskipTests` 仅用于打包，不代表测试通过。启动制品为 `shiwushop-app/target/shiwushop-app-1.0-SNAPSHOT.jar`。

通过环境变量或不入库的 `local-data/application-local.yml` 配置数据库、Redis、稳定的隐私加密密钥及短信索引密钥。不要将真实密码、AccessKey、私钥或 Cookie 放入源码。会员/营销使用 `SHOP_MEMBER_ENABLED`、`SHOP_MARKETING_ENABLED`；开启会员时须设置固定的 `SHOP_MEMBER_REWARD_START_AT`，不要在每次启动时改成当前时间。OpenSearch 查询与同步分别由 `SHOP_SEARCH_DISCOVERY_ENABLED`、`SHOP_SEARCH_WORKER_ENABLED` 控制。

物流使用官方 `RocketMQTemplate` 和 Remoting 客户端，连接 `SHOP_SHIPMENT_ROCKET_NAME_SERVER`，不是 Proxy gRPC 地址。须核验 Broker timer、至少24小时定时上限、Topic 和消费者组后，才为本次启动设置 `SHOP_SHIPMENT_ROCKET_PREFLIGHT_VERIFIED=true`。保留数据库到期补偿及消息幂等。

Windows IDEA 可用仓库 [.run 配置](.run/ShiwushopApplication.run.xml) 启动 `LocalShiwushopApplication`；该入口先运行 [本地 MQ 预检](deploy/rocketmq/start-local.ps1)，成功后启动应用。Docker 未就绪或预检失败时不绕过检查。其他环境运行 `ShiwushopApplication` 或 JAR，并按实际环境完成相同预检。

## 模拟支付接口

先 `GET /users/csrf`，保留服务端 Cookie；登录后继续使用更新后的会话及 CSRF 令牌。

| 方法及路径 | 行为 |
| --- | --- |
| `POST /orders/{orderId}/payment` | 创建/复用支付尝试，返回 `LOCAL_SIMULATION`，不付款 |
| `POST /orders/{orderId}/payment/simulate` | 无需请求体；按数据库金额确认本人订单并落库 |
| `GET /orders/{orderId}/payment` | 读取持久化付款状态 |
| `POST /orders/{orderId}/payment/sync` | 同步已有记录；不将待付款订单自动改为成功 |

写请求携带 `X-CSRF-TOKEN`。重复确认不会重复入账；越权、过期、关闭和真实渠道订单不能通过模拟接口付款。前端应明确显示“不扣真实资金”，并重新读取订单状态。

## 测试

[compose.test.yml](compose.test.yml)提供回环地址隔离 MySQL/Redis。普通回归使用 MySQL `13306`、Redis `16379`；启动前检查端口归属，勿指向开发或生产库。

```powershell
docker compose -p shiwushop-trial -f compose.test.yml up -d --wait mysql redis
mvn -B verify
```

普通 Maven 回归和真实系统测试分别验证：真实 MQ、搜索、重启、故障及多进程用例需要各自隔离资源和显式运行配置，不能凭 `BUILD SUCCESS` 认为全部执行。以每次 JUnit XML 的实际执行、失败和跳过记录为准。本版本的模拟支付已有真实 HTTP、MySQL/Redis、并发重复确认及独立 JVM 重启验证；真实资金和生产容量未在该验证范围内。

## 文档与提交边界

公开仓库保留本 README、MIT 许可证、业务源码与测试、Maven 配置、迁移和可复用部署脚本。内部接口文档、工程文档、验收记录、流程图、协作任务及原始证据在本地文档中心维护，不随代码上传；公开说明不依赖本机绝对路径。

不提交 `AGENTS.md`、`.idea`、`local-data`、`local-backups`、`logs`、`target`、数据库导出、真实账号清单或凭据。不提交任务临时脚本和运行现场。历史失败记录在本地保留。

## 许可证

[MIT](LICENSE)
