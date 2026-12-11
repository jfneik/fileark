# 更新日志（Changelog）

本项目遵循 [Keep a Changelog](https://keepachangelog.com/zh-CN/1.1.0/) 格式，
版本号遵循 [语义化版本](https://semver.org/lang/zh-CN/)。

## [1.2.0] - 2026-10-12

### 新增
- **深浅双主题工作台控制台**（`fileark-ui/src/styles/theme.css` + `src/status.ts`）：228px 固定侧边导航栏 + 52px 吸顶顶栏，默认 Obsidian Slate 深色模式并支持一键切换浅色模式（首帧防闪白注入）；本地离线可变字体（Inter / JetBrains Mono），自定义骨架屏与空状态引导；Bento 仪表盘 + 分段存储占比条；重复组 Keep vs Quarantine 差异对照卡片；相似图透明棋盘格灯箱对比；规则 `IF → THEN` 逻辑卡片；执行中心事务审计弹窗
- **重复组保留策略可选**：扫描查重页支持选择保留策略（保留最新/最旧/路径最靠前，对应后端 `KeepStrategy`），实时标识“保留”与“移入安全区”副本，前端 `pickKept` 与后端决胜规则一致
- **取消进行中的扫描**：运行中扫描支持一键取消，接入 `POST /api/scans/{id}/cancel`
- **规则手动应用到目录**：规则管理支持对已扫描目录执行 dry-run 试运行预览 → 创建计划 / 创建并执行，打通 `RULE_APPLY` UI 闭环
- **设置项真删除**：新增 `DELETE /api/settings/{key}`（`SettingsStore.remove`），设置项可彻底移除
- **Web 与领域层回归测试**：测试集扩充至 89 个测试（覆盖核心模型、异常、事务回滚、崩溃恢复、目录监控防递归、缩略图缩放与规则校验）

### 修复
- 目录监控 + `MOVE` 规则统一以监控根目录为 `baseDir` 并跳过空操作，消除监控自触发递归风险
- 缩略图接口改用 `double` 等比缩放与 `TYPE_INT_ARGB`（配合 `NOFOLLOW_LINKS`），避免整数除法失真与透明图黑底；`DHash` 改为线程安全的局部灰度画布直接绘制
- `TransactionalExecutor` 改为 64 槽分段锁，部分回滚失败明确进入 `NEEDS_REVIEW`；`RecoveryService` 支持多未完成计划循环恢复及 `PENDING + WAL` 场景；`QuarantineManager` 增加安全区边界 containment 校验
- `SqliteDuplicateStore` 合并为单次 `LEFT JOIN` 查询；`PathTemplate` 与 `RuleEngine` 补齐跨平台路径穿越校验与正则编译缓存
- `RecoveryRunner`（`@Order(1)`）严格先于 `BrowserLauncher`（`@Order(2)`）启动；SSE `DONE` 事件自动回填小目录已索引计数，修复 `confirmed` 负载解析边界

## [1.1.1] - 2026-10-07

### 性能
- **增量哈希复用 N+1 修复**：原先逐文件查库（每次新开 SQLite 连接），2 万文件二次扫描比首次慢一倍（100.7s vs 47.5s）；改为单条 SQL 全量预取（`FileRepository.allKnownHashes`，同三元组取最新）+ 内存 `path|size|mtime` 匹配，二次扫描降至 25.5s、复用率 100%
- 新增万级规模基准脚本 `scripts/bench_large.py`（20,000 文件 / 251MB：首次扫描 27s ≈ 740 文件/秒，RSS ≈ 260MB）

### 新增
- 桌面打包脚本实测通过：jpackage 产出 123MB 免安装 `.app`，独立运行验证（补齐 `java.xml/java.logging/jdk.crypto.ec` 模块；staging 只装主 jar）

## [1.1.0] - 2026-09-29

### 新增
- **一键清理全部重复组**（`DUPLICATE_CLEANUP_ALL`）：一次扫描的全部确认组合并为一个计划，一次预检一次执行，可整体撤销
- **CSV 报告导出**：`GET /api/scans/{id}/duplicates/export`，Excel/WPS 可直接打开，用于留档与人工核对
- **受保护目录**：设置 `scan.excludes`（逗号分隔目录名）扩展扫描排除范围，被排除目录永不进入索引
- **相似图片页面**：dHash 检测结果缩略图网格展示（点击放大、阈值可调）
- **缩略图接口**：`GET /api/files/{id}/thumbnail`（只接受已索引档案 id）
- **人工复核闭环**：`NEEDS_REVIEW` → 标记已复核 → `ACKNOWLEDGED` 终态
- **扫描根目录防呆**：拒绝扫描磁盘根目录与整个用户主目录
- **一键启停脚本**：`scripts/start.sh` / `scripts/stop.sh`
- **启动自动打开浏览器**（headless 自动降级，`app.auto-open-browser=false` 可关）
- **安全区一键清除到期**（`purge-expired`，需 `confirm=true`）
- **GitHub Actions CI**：后端 `mvnw verify` + 前端构建
- 扫描输入支持 `~/Downloads` 写法；页面时间本地化展示；扫描历史一键重扫

### 修复
- 启动恢复补全：上次中断的 RUNNING 扫描现在会被标记 FAILED（此前永远显示"扫描中"）
- 监控目录停止时误伤 settings 中子串相同的其他目录（字符串 replace 逻辑移除）
- 自定义父 POM 缺少 `-parameters` 编译参数导致 Spring 6.1 `@PathVariable` 全部 400
- 深色模式系统下页面画布发黑、标题不可读（未声明背景色）
- 事务执行器安全区目标路径双重生成 UUID 导致撤销日志与实际去向不一致（P0）
- 回滚顺序违反 LIFO 导致新建空目录残留（属性测试发现）
- 执行器移入安全区未登记 `quarantine_item`，安全区页面永远为空
- 监控器启动竞态（异步注册丢事件）与新建子目录不补扫

### 安全
- 服务默认只监听 `127.0.0.1`（此前绑定全部网卡，局域网可访问）

## [1.0.0] - 2026-09-29

### 新增
- 首个完整版本：两阶段指纹查重（size 分桶 → 抽样哈希 → 虚拟线程并行全量 SHA-256）
- 自实现文件事务：预检 + 撤销日志 + 六状态计划状态机 + 崩溃恢复
- 规则引擎（优先级首条命中）与路径模板（防目录穿越）
- 安全区（uuid 改名、30 天保留期、可恢复）
- 目录实时监控（WatchService + 防抖 + 文件稳定性检查，绑定持久化）
- 手写 dHash 感知哈希 + 并查集相似图分组
- SQLite 单文件存储 + 内置版本化迁移器；Spring Boot REST/SSE 后端；Vue 3 + Element Plus 控制台
- 测试体系：单元 / jqwik 属性测试 / 故障注入 / ArchUnit 架构守护 / E2E 基准脚本
