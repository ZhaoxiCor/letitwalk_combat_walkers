# Changelog

## 0.0.50 — 机炮 CPU/PG 负载按 CBC 节数计（候选版）

- 机炮 CPU/PG 负载改为与初速同口径：`CbcCannonHeadClassifier.classifyAutocannon` 调用 `autocannonLoad(barrelTravelled)`，每个 CBC `barrelTravelled` 节（炮管、复进簧等可装弹的 `IAutocannonBlockEntity`，炮闩不计）计一节；系数不变（CPU `1.0 + 0.1 × 节`、PG `1.0 + 0.2 × 节`）。`displayLength()`、`barrelLength`/`barrelCount` 与 `CannonMountInfo` 协议字段不变；`autocannonLoad(int)` 函数本身不变，只是实机分类传入的节数从纯炮管数改为 CBC 节数；大炮负载公式与输入不变。
- 影响举例（真实装配）：“复进簧 + 2 炮管 + 炮闩”的铸铁/青铜机炮：CPU 1.2 → **1.3**、PG 1.4 → **1.6**（3 节），显示长度仍 4；无复进簧的 2 炮管 + 炮闩：仍为 CPU 1.2 / PG 1.4（2 节），显示长度 3；`autocannonLoad(4)` 仍为 1.4/1.8。
- 同步更新 GameTest 预期：`CbcCannonMountGameTests`（真实铸铁机炮 head 与站点负载 1.3/1.6；青铜 + 复进簧 1.3/1.6；青铜无复进簧新增 1.2/1.4 断言）、`MountedStationRuntimeGameTests` 与 `MountedCannonSableGameTests` 常量 `EXPECTED_CPU=1.3 / EXPECTED_PG=1.6`、`CbcBindingAimGameTests` 合成头负载改为按 `barrels + 1` 节计。
- 验证：NeoForge `21.1.248` 下离线构建通过；JUnit `11/11`；清空 `run/world` 后完整 GameTest `137/137`（33.06 s）。真实装配的 `MountedStationRuntimeGameTests`（含 `EXPECTED_CPU/PG` 常量）、`MountedCannonSableGameTests` 与 `CbcCannonMountGameTests` 的站点负载断言全部随新口径更新并通过；实机界面/HUD 中的 CPU/PG 读数观感仍需客户端确认。

## 0.0.49 — CBC 机炮初速口径对齐（候选版）

- 机炮炮口初速/提前量改为与 CBC 5.11.7 `MountedAutocannonContraption#fireShot` 的 `barrelTravelled` 完全同口径：从炮闩（`startPos`）沿炮口方向（`initialOrientation`）逐节检查装配体的 `presentBlockEntities`，每个可装弹的 `IAutocannonBlockEntity` 节（炮管、复进簧等）计 1 节；炮闩不计，遇到缺失/非机炮/已被占用（`ItemCannonBehavior.canLoadItem` 为假）的节停止。新增 `CbcCannonHeadClassifier.countAutocannonBarrelTravelled(MountedAutocannonContraption)` 与 `Head.autocannonBarrelTravelled` 字段；`Head.autocannonLeadSpeed` 与 `CbcCannonMountStation` 两处实时初速重算都改用该节数（此前用只数 `AutocannonBarrelBlock` 的 `barrelLength`，漏掉复进簧）。
- `Head.barrelLength`/`barrelCount` 仍是实际炮管方块数，`displayLength()` 与 CPU/PG 负载公式 `autocannonLoad` 不变（本模组自己的显示与平衡口径，不是 CBC 算法）。例：“复进簧 + 2 炮管 + 炮闩”的青铜机炮现在按 3 节算初速 `3.0 + 3 × 1.5 = 7.5` 格/刻（旧口径 6.0），显示长度仍为 4、负载仍为 CPU 1.2 / PG 1.4。铸铁同构型仍为 9.0（`max_speed_increases=2` 封顶，旧口径碰巧一致）；大炮的 `autocannonBarrelTravelled` 恒为 0。
- 兼容性：`Head` 记录末尾追加字段，旧的 5 参数构造器保留（新字段为 0、初速为 0，行为不变）；`barrelLength`、`load`、`displayLength` 等既有访问器不变。
- 验证：NeoForge `21.1.248` 下离线构建通过；JUnit `11/11`；清空 `run/world` 后完整 GameTest `137/137`（31.97 s）。新增真实装配用例 `autocannonMuzzleSpeedCountsRecoilSpringAsCbcBarrelSection`（青铜 + 复进簧 + 2 炮管：真实炮管 2、CBC 节数 3、初速 7.5、显示长度 4、负载 1.2/1.4）与 `autocannonMuzzleSpeedWithoutRecoilSpringCountsOnlyBarrels`（青铜 + 2 炮管无复进簧：节数 2、初速 6.0、显示长度 3）；既有铸铁真实机炮用例追加 `autocannonBarrelTravelled=3` 断言，大炮用例追加其为 0。实机脚本自行开火/命中的手感仍需客户端实机确认。

## 0.0.48 — 方块界面精简与玩家说明（候选版）

- 精简三个带界面的功能方块，只保留可操作控件、状态、必要页码与简短悬浮提示：
  - 战斗步行机控制器：移除建造开关、步态优化的状态说明段落与核心槽长提示；配置行收紧，鼠标悬浮仅保留功能名和“点击切换”。属性、配置、核心三页及原有开关/槽位行为不变。
  - 战斗步行机控制椅：移除火控解锁的状态说明及其重复提示；面板收紧为标题与已解锁/已锁定按钮，键盘映射、重置/清除、红石频道、标记面与 HUD 操作提示保留。
  - 战斗步行机武器代理器：移除右栏整块常驻帮助文字及不再使用的折行绘制代码；保留左右列、武器/弹药过滤/炮座槽位、两轴绑定按钮、滚轮翻页、页码/滚动条、物品与按钮的简短悬浮提示。供弹、权限、绑定和界面输入逻辑不变。
- 清理中英文语言文件中不再使用的 13 组键（两种语言各剩 326 键，键集合一致）；物品与方块悬浮说明不属于方块界面，未移除。
- 新增玩家向纯文本 `docs/战斗步行机模组说明.txt`：概述战斗化、六项属性、核心、建造/步态/火控/弹药与目标规则，逐一方块说明功能与操作，并记录 Let It Walk!、Sable、Create、Create Big Cannons、Dashpanels、Create Offroad、Sable Life、Xaero 地图的联动或依赖边界。

## 0.0.47 — 战斗步行机目标锁定开关（候选版）

- 在 COMMON 配置 `[targeting]` 新增 `lockCombatWalkers`，默认 `false`：准星辅瞄和自律炮塔默认都不再锁定其他战斗步行机。需要交战时由服务器配置显式设为 `true`。
- `EngagementPolicy` 读取新开关作为 `COMBAT_WALKER` 的基础资格；`AssistTargetSensor` 在枚举战斗步行机时执行策略过滤，修正此前直接灌入辅瞄候选、绕过策略的问题。关闭后自律扫描不登记新航迹，已有航迹、分配和每 tick 复验也被同一策略拒绝。
- 开启后仍遵守 `0.0.46` 自律同队实际驾驶员排除：同队排除，异队、无队伍、无驾驶员可交战；辅瞄不加同队规则。自己、自身 Sable 子空间和已损毁机体始终排除，其他目标类别与武器门禁不变，无新增持久化或网络格式。
- 验证：NeoForge `21.1.248` 离线构建成功；JUnit `11/11`；三次清空测试世界后的完整 GameTest 均 `135/135`（19.76s、19.55s、19.48s）。新增配置开关用例，扩展现有真实装配辅瞄用例核对关闭/开启，既有同队 IFF 用例改为显式允许步行机，其余全部回归通过。
- 规划同步：架构共识新增第 18 节，按 `0.0.47` 实际代码对账已完成项、部分完成项和未完成项；修正第 16 节同队规则在新开关下的前置条件。`feature/p2-performance-fire-receipts` 合入 `main`。本节只同步文档和分支，不改变代码、产物哈希或上述测试结果。

## 0.0.46 — 自律火控同队驾驶员战斗步行机排除（候选版）

- 自律火控目标分配新增一条 IFF：若另一台战斗步行机当前有玩家实际乘坐与本模组控制椅关联的座位，且该驾驶员与开火步行机驾驶员的计分板队伍相同，则排除该目标。无人的战斗步行机继续保持原有敌对资格；异队、无队伍、开火方无队伍或仅是同队玩家驾驶别的步行机都不排除。
- 新增 `ActiveCombatWalkerPilotResolver`，按玩家当前直接乘坐的 `ControlChairSeatEntity`、椅子方块实体与步行机链接解析目标驾驶员，不依赖最近瞄准/开火输入。开火方自律 IFF 也优先使用实际就座驾驶员，找不到时回退最近认证输入；开火输入与回执身份不变。
- 将椅子到步行机的解析抽为 `ControlChairBlockEntity.resolveWalker`，由 HUD/权限现有入口复用。仅自律扫描、分配前过滤及每 tick 分配复验使用新规则，辅瞄策略、原有 IFF、所有开火门禁和持久化格式不变；无新增网络字段。
- 验证：NeoForge `21.1.248` 离线构建成功；JUnit `11/11`；三次清空测试世界后的完整 GameTest 均 `134/134`（19.70s、19.18s、19.65s）。新增 `autonomous_walker_team_iff` 覆盖同队、异队、无队伍、无驾驶员、其他步行机驾驶员及普通辅瞄不受影响。

## 0.0.45 — 弹道未解算诊断（候选版）

- 新增中立 `BallisticResolution` 与 `BallisticDiagnostic`：分别报告可信 `FULL`、无待发弹、读取弹匣失败、非机炮弹药、空包/无弹体、弹体构造异常、未验证飞行模型、二次阻力、参数无效、炮材属性不可用、解算未收敛，并附带实际待发弹的物品注册 id。
- `CbcRoundBallistics` 的只读探测保留每个拒绝分支的原因；`CbcBallisticsCache` 同时缓存验证档案或有界诊断，未知非空弹种也按完整物品与组件、维度缓存，不增加每 tick 临时弹体构造。
- `WeaponStation` 可选只读诊断经协调器进入 `StationFireControlReadout` 与 `CombatWalkerArmamentHudPayload`；旧构造器与既有 wire 字段保持，诊断及限制长度的 id 追加在条目末尾。站点不保存诊断、不把诊断用作授权或发射证据，未知弹种继续只跟踪不请求开火。
- 火控 HUD 在已准入且主要原因为 `BALLISTICS_UNRESOLVED` 时显示本地化的具体原因与待发弹 id（中英文同步）；其它状态保持原显示优先级。服务端仅在状态变化时记录告警，同一站点最小间隔 100 tick。
- 验证：NeoForge `21.1.248` 离线构建成功；JUnit `11/11`；三次清空测试世界后的完整 GameTest 均 `133/133`（23.65s、21.18s、19.56s）。新增真实装配空包机炮诊断、有效/空包/空弹匣/错误物品探测分类、拒绝诊断缓存、HUD wire/枚举/截断测试。

## 0.0.44 — NeoForge 21.1.248 兼容修复（候选版）

- 修复 `0.0.43` 在目标整合包的 NeoForge `21.1.248` 上于模组加载前失败：`requires neoforge 21.1.268 or above ... Currently, neoforge is 21.1.248`。
- 开发与测试运行时从 `21.1.268` 调整为实际目标环境 `21.1.248`，元数据要求同步改为 `[21.1.248,21.2)`；不是仅放宽声明而继续用 `21.1.268` 编译。
- `0.0.44` 包含 `0.0.43` 的全部审查修复与 P2 性能/开火回执改动。
- 在 NeoForge `21.1.248` 上重新构建成功，JUnit `9/9`，连续三次清空测试世界的完整 GameTest 均 `132/132`（约 19.76s、22.29s、19.67s）。
- 旧 `0.0.43` 已按哈希核对后备份，并由 `0.0.44` 替换指定 PCL 测试实例 `mods` 内的文件；整合包加载器与其余模组未改动。

## 0.0.43 — 审查修复候选版（尚未发布、尚未部署）

### P2 性能与开火回执（`feature/p2-performance-fire-receipts`）

- 新增中立 `FireReceipt` / `FireOutcome` / `FireReason` / `FireReceiptSink` 契约。`CONFIRMED` 仅表示适配器观察到实际弹体发射；`SUBMITTED_UNCONFIRMED` 不冒充开火，`NOT_DISCHARGED` 附带有限原因。`ExecutionResult` 仍只负责每 tick 的执行/展示状态。
- 训练枪械在同步命中链路完成或弹体被世界接受后确认；弹体创建/加入失败时返回 `DISPATCH_FAILED`，不计确认发射。
- CBC 5.11.7 自动炮与重炮通过版本钉选的只读 MixinExtras `@WrapOperation` 观察原生发射链的 `addFreshEntity(projectile)`。只有弹体类型且被世界接受才计入确认；普通弹壳或实体不计。CBC 原生调用返回但未观察到发射时只发“已提交、未确认”。
- 服务端回执收集器为每个站点流分配代号、事件序号与累计确认数；按 tick 合并为有界批量包，仅发送给当前有效的驾驶员 HUD 会话。客户端重组器按会话代号、流代号和序号去重，忽略旧包，并用服务端累计数对账；回执不写存档，不驱动弹药、冷却或授权。
- 新增 `CbcBallisticsCache`：缓存只含不可变核验档案与实际单发样本、维度键，不保留临时弹体；跨站点共享，数据包重载及服务器停止失效。移除站点每 20 tick 无条件重探，未知/未解算弹种也缓存，避免重复构造。
- 自律 CBC 站点在射速信用未满时最多每 4 tick 刷新一次跟踪解算，并跳过炮口视线射线；信用窗口打开后每 tick 新鲜解算并检查视线，原生调用前仍经过安全、准入、射程、俯仰、对准稳定、弹药与冷却门禁。
- 无激活自律站时跳过航迹快照、IFF 与分配器；保留手部适配器实例直到驱动/描述变化；武装展示读数单次收集。HUD 武装快照在稳定会话内按每 4 tick（5 Hz）重建，新会话代号立即完整重发。
- 修复既有辅助瞄准拥挤目标用例对实体查询顺序/随机 UUID 的隐式依赖：按距离与明确重插顺序构造共享表淘汰场景，使连续干净世界回归可重复。

### 行为修复

- 目标策略：中立生物默认允许锁定；未知且无明确标记的模组生物按敌对处理；保留已知无害原版生物白名单。
- CBC 自动机炮接管改为纯运行时租约，核心移除、销毁、区块/维度卸载时确定性释放。
- 训练武器统一驾驶员伤害归属与友伤策略；清标记、换枪、卸枪按玩家背包、相邻容器、落地顺序退还实弹。
- HUD 驾驶输入改为显式会话/代次，重新开始强制重发基础、武装与辅助瞄准快照。
- 自律 CBC 自动机炮按炮 Material 实时弹丸寿命扩展提前量与下坠预测；未覆盖距离或未收敛时禁止开火。
- 自律 CBC 自动机炮索敌与开火距离上限设为 64 格。

### 工程与测试

- 新增 MIT `LICENSE`、`README.md`、本变更记录与发布门禁脚本。
- 第三方依赖由 `dependencies.lock.json` 锁定大小、SHA-256 与来源，构建前自动校验。
- 移出仓库内的个人 JDK、代理与信任库配置。
- 收紧 NeoForge、Create、Create Big Cannons、Sable、Let It Walk、Dashpanels、Offroad、Sable Life 的实测版本范围。
- 新增 JUnit 纯逻辑测试；真实装配 GameTest 与结构模板迁入独立 `gametest` 源码集，不进入生产 JAR。
- `runGameTestServer` 自动清理生成的测试世界，完整回归基线为 JUnit `3/3`、GameTest `132/132`。
