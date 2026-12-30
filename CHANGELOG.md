# Changelog

## 0.0.71 — CBC炮座代理（候选版）

- **新增方块与物品 `cbc_mount_proxy`（CBC炮座代理）**：注册方块、方块实体、物品、创造模式标签入口、方块状态/模型、掉落表、配方与中英文文本。代理方块实体持久化一个相邻炮座绑定（`BoundMount`），运行期租约（`leaseActive`）不写 NBT、不随同步包恢复。
- **绑定规则**：紧邻唯一空闲 CBC 炮座（可转动 `cannon_mount` 与固定 `fixed_cannon_mount` 均支持）放置时自动绑定；空手右键在相邻空闲炮座间循环切换；空手潜行右键解绑；一个代理只绑定一个炮座、一个炮座同时只能被一个代理占用；代理与炮座必须位于同一 Sable 子层且曼哈顿相邻。代理/炮座移除、炮座破坏时绑定与注册表条目同步失效。
- **控制权移至代理**：生产站点发现改为 `CbcMountProxyRegistry`（按代理位置登记、变更即递增修订号并并入 `ArmamentStations.mountedRevision`），只有绑定到有效代理且已装配的炮座才会生成站点；未绑定炮座不生成站点、不进入接管，CBC 原生轴输入、红石、装配/拆解与开火路径完全不变。绑定后的站点继续沿用既有炮塔逻辑（跟随鼠标瞄准、辅瞄/自律机炮、供弹与弹壳回收、安全锁与停火回正），站点 ID 仍为 `cbc_mount:<炮座位置>`。武器代理器火炮页与 `CbcCannonMountCatalog` 仅列出已绑定炮座。
- **先回正再交还**：解绑、拆除代理时，可转动炮座先以 4°/tick 偏航、3°/tick 俯仰回正至装配默认姿态，回正期间保持接管并继续压制原生开火/红石，到位后才清除接管并恢复原生控制；固定炮座无执行机构立即交还。步行机主动脱离（核心释放/结构变化）时保留绑定并立即结束租约，沿用原行为。存档重载后代理在服务器 tick 中补登记绑定（相邻炮座尚未载入时持续重试）。
- **旧存档不迁移**：升级后所有未绑定代理的 CBC 炮座均退回原生玩家控制，不自动生成代理或绑定。
- **测试**：新增 `MountedStationRuntimeGameTests.mountProxyGatesWalkerControlAndParksBeforeNativeReturns`（真实 CBC 机炮：未绑定无站点且原生红石开火有效；自动绑定与一对一占用；绑定后取得租约并瞄准、压制外部红石；解绑后站点消失、炮座继续回正、回正期间原生开火仍被压制、到位后轴输入与红石开火恢复）；真实 Sable 船体相关既有用例补放并绑定炮座代理，并在挂载用例中断言未绑定时无站点、无接管。完整干净世界 GameTest **191/191 通过**。JUnit 75 项中 10 项既有失败（`WalkerDamageAmplifierTest` / `WalkerHealthEquipmentTest` 旧数值断言，与 `main` 基线一致）。

## 0.0.70 — 自机炮弹/机炮免伤与无雷达控制器时隐藏绿色锁定框（候选版）

- **自机炮弹/机炮免伤**：新增 `CombatWalkerShotOwnership`。CBC 炮座站开火时在同步原生 `fireShot` 周围压入开火步行机 UUID 上下文；新生成的炮弹写入持久归属标记并加入自机受击框的 `untouchableEntities`，`EntityJoinLevelEvent` 同时让爆炸生成的破片/霰弹/葡萄弹 `ProjectileBurst` 继承归属。CBC 弹丸碰撞（`AbstractCannonProjectile.clipAndDamage`）、弹丸爆炸（`Explosion.explode`，含 flak/榴霰弹/流体弹等无 vanilla source entity 的自定义爆炸）与破片飞行（`ProjectileBurst.tick`）都在归属上下文中执行；`CombatWalkerDamage.hurt` 在去重前统一拒绝归属等于受击步行机的伤害。炮弹/机炮对其他步行机、外部弹丸及玩家伤害保持不变。
- **HUD 绿色锁定框门禁**：`CombatWalkerRadarHudPayload` / `RadarHudUpdate.Config` 新增 `missileRadar` 标志（协议版本升至 **7**），仅当雷达控制器（导弹雷达）已安装并由在座驾驶员激活时为真。`MissileTargetHud` 的绿色/红色目标框、锁定菱形与距离/方位提示改为仅在 `WalkerRadarHud.missileRadarActive()` 时绘制；未安装雷达控制器时即使光雷达开启也不再绘制绿色框。黄色准星辅助瞄准框由 `CombatWalkerPilotHud.renderAimAssistOverlay` 独立绘制，保持原样。
- **测试**：新增 `CombatWalkerDamageSettlementGameTests.ownOrdnanceNeverDamagesFiringWalker`（自机归属弹丸/爆炸/开火上下文均不结算伤害，其他步行机归属弹丸仍正常结算；CBC 实体加入回调正确写入开火者归属），并扩展 `RadarHudPayloadGameTests` 验证 `missileRadar` 标志在仅光雷达、仅导弹雷达、两者同时安装时的往返与配置变更下发。完整干净世界 GameTest `190/190` 通过。

## 0.0.69 — 修复雷达与准星辅助瞄准锁定自机受击框代理（候选版）

- **根因**：0.0.68 新增的服务端 `CombatWalkerHitbox` 是覆盖整台机甲的隐形 `Mob`（`LivingEntity`）伤害接收代理。雷达与准星辅助瞄准的通用生物扫描把它当作未标记的模组敌对生物，且交战策略未识别该内部代理，导致光雷达中央出现自机接触、开启辅助瞄准后始终锁定自机包围盒中心。
- **修复**：`AssistTargetSensor.collectRaw` 在通用 `LivingEntity` 候选阶段直接跳过 `CombatWalkerHitbox`；其他战斗步行机仍仅通过 `COMBAT_WALKER` 来源按 `lockCombatWalkers` 开关参与。`EngagementPolicy.isEngageable` 同时拒绝解析到 `CombatWalkerHitbox` 的 `LIVING` / `PLAYER` 目标键，防止旧轨道或直接调用绕过传感器过滤；伤害路由与 `canDamage` 不变，受击框仍正常向所属步行机转发伤害。
- **测试**：`RadarRuntimeGameTests.ownHitboxProxyIsNeverRadarOrAssistTarget` 构造绑定自机的受击框代理，验证即使四项锁定开关全开，交战策略、辅助传感器与雷达扫描均不接受该代理，辅助瞄准不会锁定自机，且仍能正常锁定代理后方的真实敌对目标。完整干净世界 GameTest `189/189` 通过；JUnit `65/75`，10 项既有失败仍为 `WalkerDamageAmplifierTest` / `WalkerHealthEquipmentTest` 的旧装备数值断言，与 `main` 基线一致。

## 0.0.68 — 步行机受击框代理、方块改动兜底与破片命中修复（候选版）

- **通用命中上下文与伤害事件**：新增 `CombatWalkerHit` / `CombatWalkerHitType`（MELEE / PROJECTILE / EXPLOSION / BLOCK / OTHER）、`CombatWalkerDamageEvent.Pre`（可取消、可改伤害）与 `Post`（实际伤害、护盾/装甲损失、是否损毁），伤害入口统一走 `CombatWalkerDamage.hurt(...)`；`CombatWalkerHitDedup` 按类型去重：投射物按直接实体、近战按攻击者、爆炸与方块兜底每步行机每 tick 一次、OTHER 仅显式 token 去重，上限 256 条/步行机/tick 失败开放。
- **纯服务端隐形受击框代理**：每台实战状态的战斗步行机对应一个 `letitwalk_combat_walkers:combat_walker_hitbox` 代理实体（`broadcastToPlayer=false`、`clientTrackingRange(0)`、不存档、空 `tick()`、无 AI/物理/药水/推挤/击退），由核心 tick 驱动位置与整机包围盒（核心船体 + 全部加载依赖刚体）；`hurt` 全额转发核心，建造模式/销毁/卸载/停服时移除。新增最低优先级目标 goal 使空闲敌对生物锁定代理（每 20 tick 错峰扫描），代理视线改为指向包围盒最近表面；新增通用配置 `hostileMobs.targetWalkers`（默认 true）。
- **方块改动兜底**：`Level.setBlock`、`Level.destroyBlock`、`onExplosionHit` 统一接入 `CombatWalkerBlockGuard`——存活且非建造模式步行机的结构方块被外部替换/破坏时拒绝改动并结算 `BLOCK` 保底伤害（配置 `blockChanges.fallbackDamage`，默认 8.0，0 为仅保护不造伤）；同一方块属性变化放行，玩家手动挖掘只拒绝不造伤，内部编辑走 `exempt`，爆炸毁块不重复计费也不掉落方块战利品。
- **高速弹射物扫掠层**：`CombatWalkerProjectileSweep` 记录每个弹射物 tick 起点，在 `LevelTickEvent.Post` 用 tick 内线段对步行机各刚体包围盒做真实"单 tick 隧穿"检测（起点终点均在盒外且穿过盒体），命中按弹射物自身伤害（`getBaseDamage()`/`getDamage()`/`damage` 等反射读取，否则用 `projectileSweep.fallbackDamage`，默认 6.0）结算为 `PROJECTILE`；每个（弹射物, 步行机）只计一次，若当 tick 已有同一弹射物/爆炸/方块兜底命中则跳过。
- **破片命中修复（CBC 破片榴弹 / 葡萄弹 / 机炮高爆破片共用 Ritchies ProjectileBurst）**：
  - `ProjectileBurstSableEntityQueryMixin` 在实体查询前把 Sable 地块坐标的方块命中点投回世界坐标，原方块命中结果保持不变，CBC 方块伤害与方块守卫继续工作；
  - `ProjectileUtilHitMixin` 在 `ProjectileUtil.getEntityHitResult` 返回时显式检查该等级的活动步行机代理（原版按实体所在 section 查询会漏掉跨越整个机体的代理包围盒），沿用相同谓词与扫掠裁剪并取最近命中；
  - `CombatWalkerHitbox.noPhysics` 改为 false（Ritchies `canHitEntity` 拒绝 `noPhysics` 实体；代理仍无任何物理/AI tick，尺寸刷新时临时置回避免位置修正）。
  结果：破片按 CBC 原版实体通道逐发命中代理并读取真实伤害（`shrapnel_burst` 8.0、`grapeshot_burst` 15.0、`flak_burst` 6.0；每发计时忽略无敌帧）。
- **验证**：完整真实 Sable GameTest `188/188` 通过（含 HE 爆炸、AP 直击 4 格/tick 与 1 格/tick、破片/葡萄弹/机炮破片逐发伤害断言、代理生命周期与 Zombie/Pillager 仇恨及配置开关、方块兜底与爆炸不重复计费、扫掠自身伤害/保底/去重/不重复计费）。JUnit 75 项中新增去重与扫掠几何用例全部通过，仅剩既有 10 项 `WalkerDamageAmplifierTest` / `WalkerHealthEquipmentTest` 基线失败；`build -x test` 通过。

## 0.0.67 — 战斗步行机通用伤害入口（候选版）

- **任意伤害类型默认放行**：新增 `CombatWalkerDamage.hurt(ServerLevel, BlockPos, float, DamageSource)` 与 `hurt(WalkerCoreBlockEntity, float, DamageSource)`。前者从被命中的步行机结构方块解析所属核心（沿用 Sable 子层归属规则），后者用于已有核心的调用方；任意原版或模组 `DamageSource` 均可传入，包括魔法、凋灵、冰冻、音波、闪电与自定义伤害类型。模组自身的玩家近战、弹射物与爆炸监听统一改走该入口。
- **仅保留环境伤害黑名单**：`CombatWalkerProtection` 改为按完整伤害类型 ID 匹配 9 个环境类型（`minecraft:in_fire`、`on_fire`、`lava`、`hot_floor`、`fall`、`fly_into_wall`、`in_wall`、`cramming`、`drown`）；其他原版类型、任意命名空间的模组类型以及无法解析键的自定义 Holder 默认允许。`mymod:fall` 不会因路径重名被误判。
- **保留既有约束**：仍要求已转换为战斗步行机、建造模式关闭且未损毁；进入伤害后继续按当前装备计算护盾/装甲减伤并走护盾优先、溢出到装甲、装甲归零摧毁的流程。未经过本模组监听且未调用通用入口的外部伤害不会自动作用于步行机。
- **验证**：新增 JUnit `CombatWalkerProtectionTest` 两项（9 个环境类型精确命中黑名单；魔法/凋灵/冰冻/音波/闪电/模组伤害/异命名空间 `fall`/空值均默认放行）通过；完整 JUnit `45/55`，10 项旧装备数值断言失败与 `main` 基线一致。`build -x test` 通过；清空测试世界后完整真实 Sable GameTest `170/170`（23.48 s）通过。

## 0.0.66 — 控制椅按键独占（候选版）

- **按控制椅键位表独占物理键**：主动驾驶控制椅且没有打开任何界面时，仅在控制椅键盘界面分配了 `PilotFunction` 的物理键会被独占。该键的键盘事件不再进入原版 `KeyboardHandler` 的快捷键处理（ESC 暂停、F1/F2/F3/F11、调试组合键等），同时 `KeyMapping.set/click/setDown/isDown/consumeClick` 会屏蔽共享同一物理键的全部按键映射，因此原版 Q 丢弃物品、Shift 下座、E 打开背包、数字键切换物品栏、F 交换副手、Tab 玩家列表，以及其他模组通过 `KeyMapping` 绑定到该键的功能都不再触发；控制椅自身的驾驶功能仍通过原始 GLFW 键状态与 `InputEvent.Key` 正常工作。
- **未绑定键与其他状态保持原样**：物理键在控制椅键盘界面没有分配功能时不做任何拦截，其原版/模组功能照常执行。左右 Shift 分别判断是否被绑定，不再因为一侧 Shift 已绑定而压制另一侧未绑定 Shift 的下座/潜行；排队等待的乘客、打开背包/聊天/键盘配置等界面时也不独占。左/右鼠标仍是控制椅的固定开火扳机，其原版攻击/交互映射继续被压制；若攻击/使用/选取映射被改到未绑定的键盘键，则按普通按键正常放行。
- **边界**：独占只覆盖控制椅键盘界面可分配的键盘物理键；鼠标按键不参与该键位表。仅监听 `InputEvent.Key` 而不使用 `KeyMapping` 的原始输入处理不属于按键绑定，仍会收到该事件（本模组用它处理 Y 键切换导弹目标）。若把 Shift 与 ESC 都绑定为驾驶功能，二者均只触发驾驶功能，需先保留或腾出一个未绑定的下座键。
- **验证**：`compileJava` 与新增 JUnit `ChairKeyCaptureTest`（绑定键仅在主动驾驶、无界面、坐在控制椅上时独占；未绑定键永不独占）通过；完整 JUnit 共 53 项，10 项旧装备数值断言失败与 `main` 基线一致。

## 0.0.65 — 采矿器与 CBC 炮台自机结构遮挡保护（候选版）

- **两种红石采矿器**：`WalkerMinerRuntime` 的采矿激光器与露天采矿器共用新的 `WalkerSelfOcclusion` 自机 Sable 射线查询。目标筛选、扫描缓冲消费、已有目标复验和每 tick 挖掘进度前都检查“采矿器所在子层安装格之外”的线段是否先撞到本步行机的船体、手臂、手/腿或关节子层；被自身结构遮住的目标不进入活动目标、不累积进度、不耗电、不掉落，遮挡解除后按原规则重新选取并继续。查询只考虑本机所属 Sable 子层，不把普通世界地形或其他结构当作自机遮挡，也不加载区块。
- **CBC 跟随瞄准与开火**：活动炮座与固定炮座的炮口采样统一到 `CbcMuzzleSampler`，并补齐大炮炮口姿态（保留机炮 1.5 格、大炮 2.0 格的 CBC 出膛后退量）。跟随模式在调用瞄准执行器前先检查当前炮口到目标方向的标称弹道；会进入自机结构时返回新增可读原因 `OWN_BODY_BLOCKED`（现有中英文 HUD 已覆盖），通过 `cbw$holdCurrentAim()` 精确冻结当前炮位，不继续扫向自身、不耗弹。真正请求开火前再按当前炮口姿态与实际弹道复查一次。
- **CBC 自律开火曲线弹道**：自律机炮在原有直线炮口视线门禁之外，于射速信用窗口内按 `BallisticPath` 复现 CBC 5.11.7 的半隐式欧拉积分（线性阻力、重力、中点位置更新），使用已验证弹种的实时 profile、炮材初速和寿命，最多检查到解算飞行时间后 1 tick；若下坠/弯曲的弹道进入本机任一 Sable 子层，返回 `OWN_BODY_BLOCKED` 并清零对准稳定计数、不扣射速信用、不耗弹。原直线世界/自机视线检查保留，仍以 `LINE_OF_SIGHT_BLOCKED` 报告。
- **边界**：机炮已标定且验证的线性阻力弹种使用曲线弹道；大炮、无已验证 profile 的机炮弹种以及未装弹时退化为炮口直线检查。炮口参考点沿发射方向前 1.0 格以内视为炮管/自身安装净空；发射后的制导弹转向不属于发射前弹道检查范围。
- **验证**：新增 JUnit `BallisticPathTest` 5 项（CBC 积分、重力下坠、参数校验、两族炮口后退量）全部通过；JUnit 合计 `30/40`，10 项失败与干净 `main` 基线一致（旧的护盾/装甲装备数值断言，与本次无关）。完整真实 Sable GameTest `170/170` 通过：`armMountedMinersMineWorldTargets` 新增第三阶段，在两臂采矿器到世界目标的射线上的本机手臂 plot 写入真实石块，验证两种采矿器均不选中/不挖掘/不耗电，移除后恢复并合计耗电 0.3；新增 `realAutocannonFollowAimOwnBodyBlocksAndRecovers`，用真实装配铸铁机炮与真实 Sable 船体遮挡物验证跟随模式首个 tick 即报 `OWN_BODY_BLOCKED`、20 tick 内炮口不被旧目标带走、不耗弹，移除遮挡物后恢复瞄准与实弹射击。既有自律世界/自机遮挡恢复、真实供弹与射速测试全部保留通过。

## 0.0.64 — 拆分光雷达控制器与雷达控制器（候选版）

- **方块拆分**：旧 `combat_walker_radar_controller` 显示名改为 **光雷达控制器**（方块 ID 与核心 NBT `RadarControllerPos` 保持兼容），放在战斗步行机结构上后只激活圆形雷达 HUD 与自律开火雷达体系；新增 `combat_walker_missile_radar_controller`，显示名 **雷达控制器**（装备槽 `MISSILE_RADAR_CONTROLLER`，核心 NBT `MissileRadarControllerPos`），放在战斗步行机上后只激活导弹锁定体系。两件都是完整方块物品：创造标签、掉落表、镐挖掘标签、方块状态、方块/物品模型、合成配方、中英文名称与悬浮提示。新方块外观使用磁石纹理以便区分，配方中心为 `minecraft:target`（旧雷达为 `minecraft:observer`），避免配方冲突。
- **门禁拆分**：新增 `WalkerEquipmentRules.hasMissileRadar()` / `ArmamentCoordinator.missileRadarActive()`。只装光雷达：圆形雷达 HUD 与自律开火雷达正常，`MissileTracker` 不搜敌不锁定；只装雷达控制器且有在座驾驶员：导弹搜敌、**Y** 标记、30 tick 锁定与制导弹分配正常，不进行雷达扫描、无圆形雷达盘、自律炮位无目标；两者都装：两套并行。**N** 键扫描档位切换仍要求光雷达控制器。`RadarSensor`、`SharedTrackTable`、`EngagementAllocator`、`MissileTracker`、`SubLevelRadar` 等两套体系内部实现未改动，只调整入口门禁与 HUD 传送标志。
- **负载**：两种雷达在 `WalkerEquipmentSlot` 中各自占用 **5 CPU / 2 PG**，可同时安装（合计 10 CPU / 4 PG）；拆除方块立即关闭对应能力并释放其 5/2 负载。
- **协议**：雷达 HUD 数据包升级为第 **6** 版；`RadarHudUpdate.Config` 新增 `scope` 标志并把配置位写入独立字节。仅导弹雷达时以空圆形接触与默认占位包络下发导弹数据，客户端 `WalkerRadarHud.scopeActive()` 为假，只保留目标框、锁定菱形、标记/距离与告警，不绘制圆形雷达盘、接触点与炮弹轨迹。服务端与客户端必须同时更新。
- **验证**：GameTest `169/169`（19.89 s，含 3 项新增用例：新槽位绑定/持久化/5 CPU+2 PG、仅导弹雷达不喂光雷达 HUD/扫描/自律且与光雷达独立叠加、协议第 6 版 `scope=false` 导弹数据往返）；JUnit `25/35`，10 项失败与干净 `main` 基线完全一致（`WalkerHealthEquipmentTest` / `WalkerDamageAmplifierTest` 的旧默认装甲/护盾数值断言，与本次无关）。

## 0.0.63 — 控制椅标记面红石控制支持肢体子层（候选版）

- **根因**：`FaceActivationPayload.isValidWalkerFace` 只允许船体子层或 `SubLevelHelper.getConnectedChain(hull)` 内的子层。手臂、手部与腿是 Let It Walk 通过运动学肢体链驱动的独立 Sable 子层，不在 Sable 的连接依赖链中，因此标记在手臂/腿部方块面上的红石输出请求在服务端被过滤，按住“标记面”键对肢体上的红石装置无效。
- **修复**：`isValidWalkerFace` 在原有 Sable 连接链判断之外，接受 `WalkerWeaponSystem.isOwnWalkerBlock(core, level, pos)` 判定的本步行机所属全部子层（船体与所有 `leg.built.segments` 肢体段：手臂、手部、腿、足）。仍需方块位于已加载的 Sable 子层内且非空气；其他步行机、世界方块或其他结构不生效。信号按标记面所在子层的 plot 坐标记录并通知同子层相邻方块，因此手部/手臂/腿上的红石灯、红石粉、中继器、采矿器等均能按标记面收到 15 级弱信号。
- **测试**：新增真实 Sable 步行机 GameTest `seatedPilotMarkedFacesPowerHullArmAndLegSubLevels`（`AutonomousRealMountGameTests`）：真实装配并转换步行机，放置真实控制椅与座位、由 `SeatedTestPlayer` 就座，在船体、手臂末端段、腿末端段三个子层各放一盏红石灯并标记其相邻面；`PilotAuthority.applyFaceActivation` 后三处 `getSignal` 均为 15、`hasNeighborSignal` 为真且红石灯 `LIT` 为真；空列表释放后三处均断电。另已确认真实装配下 Sable `getConnectedChain(hull)` 不包含手臂/腿子层，旧校验必然拒绝这些标记面。JUnit `35/35`；完整 GameTest `159/159`（47.27 s）。

## 0.0.62 — 采矿器红石触发恢复为仅同子层（候选版）

- **回退外部红石供电**：`WalkerMinerRuntime.tickMiner` 的通电判定恢复为仅 `server.isLoaded(minerPos) && server.hasNeighborSignal(minerPos)`（采矿器所在 Sable 子层 plot 坐标的六个相邻面）；删除 `hasWorldNeighborSignal`（不再检查采矿器逻辑世界位置所在格及其主世界相邻格）。放在主世界或步行机其他子层、即使紧贴采矿器可见位置的红石块/拉杆也不再触发采矿器。
- **保留项**：0.0.61 的主世界坐标回退（`logicalCenter` 在方块无所属子层时直接返回主世界坐标）与限频诊断日志保留；日志字段由 `plotPower`/`worldPower` 简化为单一 `powered=<bool>`（仅同子层红石），其余字段不变：`Miner <slot> at <plotPos>: owner=<子层UUID|world> origin=(x,y,z) powered=<bool> filters=[<物品>] targets=<n> active=<bool>`。
- **测试**：`armMountedMinersMineWorldTargets` 改为两阶段：先在两臂采矿器可见位置旁的主世界放置红石块供电 60 tick，断言两个目标均未被挖、电量不变；移除主世界红石块并在各自手臂子层内放置红石块后，两者均成功挖掉目标并合计耗电 0.3。JUnit `35/35`；完整 GameTest `158/158`（39.60 s）。

## 0.0.61 — 采矿器供电与主世界坐标回退加固（候选版）

- **主世界放置回退**：`WalkerMinerRuntime.logicalCenter` 在 `Sable.HELPER.getContaining(level, minerPos)` 返回空时直接返回方块自身的世界坐标，不再用船体子层姿态变换主世界坐标（0.0.60 的船体回退会把已处于主世界的采矿器坐标再次变换到错误位置）。
- **双空间红石供电**：采矿器通电判定 = 原 `level.hasNeighborSignal(minerPos)`（同子层相邻面） **或** `hasWorldNeighborSignal(server, origin)`（采矿器逻辑世界位置所在格及其六个相邻主世界格中是否存在给该格供能的红石源）。覆盖红石源放在步行机外部紧贴采矿器可见位置、或放在另一个子层的场景；同子层内红石块供电保持原有行为。
- **现场诊断日志**：`WalkerMinerRuntime` 在每次状态变化时输出 INFO 日志（同一矿机最多每秒一条）：`Miner <slot> at <plotPos>: owner=<子层UUID|world> origin=(x,y,z) plotPower=<bool> worldPower=<bool> filters=[<物品>] targets=<n> active=<bool>`。用于判断是未通电、过滤为空/不匹配、所属子层/原点换算异常还是扫描不到目标。
- **测试**：`armMountedMinersMineWorldTargets` 扩展为两臂分别覆盖同子层红石供电（采矿激光器）与主世界外部红石供电（露天采矿器），并断言该处手臂子层与船体姿态结果不同。JUnit `35/35`；完整 GameTest `158/158`（45.13 s）。

## 0.0.60 — 装甲维修器启动扣电与手臂采矿器定位修复（候选版）

- **装甲维修器启动即扣电**：`WalkerHealthEquipment.tick` 中三种装甲维修器改为在通电且空闲时先支付整轮电量（2 / 4 / 7），支付成功才进入 40 tick 冷却；冷却结束时回复对应装甲（+2 / +5 / +10，按上限裁剪），已扣电的循环不再依赖红石信号。冷却结束若仍通电且电量足够下一轮，则立即再次扣电并开始下一轮冷却，否则待机并在下次通电时重试。启动时电量不足不启动冷却、不部分扣电、不回复。满装甲仍按原规则预付整轮电量并完成循环；已损毁步行机不扣电也不回复。
- **手臂/手部采矿器无法挖矿的根因修复**：`WalkerMinerRuntime.logicalCenter` 原先把采矿器的 plot 坐标用核心船体子层的 `logicalPose()` 换算为世界坐标；手臂与手部是独立的 Sable 子层，plot 坐标系不同，导致装在手臂末端的采矿器扫描圈偏离实际方块位置，任何目标都找不到，因而不挖、不耗电。现改为取 `Sable.HELPER.getContaining(level, minerPos)` 返回的实际所属子层姿态进行换算，子层缺失时回退船体姿态或原始坐标。船体安装、过滤、耗电、输出与断电暂停等既有行为不变。
- **测试**：`WalkerHealthEquipmentTest` 与 `WalkerHealthEquipmentGameTests` 更新为启动预付语义（启动即扣电、冷却中不重复扣、断电仍完成回复、下一轮需要通电并再次预付、电量不足不启动冷却）。`WalkerMinerGameTests` 新增真实 Sable 步行机测试 `armMountedMinersMineWorldTargets`：在两条手臂末端子层分别放置采矿激光器与露天采矿器，经 onPlace 生产钩子绑定、同子层红石供电、过滤远古残骸/钻石矿，成功破坏对应主世界方块并扣除 0.2+0.1 电量；并断言该处手臂子层与船体姿态换算结果不同（旧逻辑必然扫描错位）。JUnit `35/35`；完整 GameTest `158/158`。
- **文档与提示**：更新中英文装甲维修器悬浮提示与玩家说明中的扣电/结算时机；补充采矿器按所在子层换算世界位置的规则。

## 0.0.59 — 镗头采矿手碎岩轮上限 3 个（候选版）

- **碎岩轮计数上限**：`WalkerMiningRules.MAX_WHEELS` 从 32 改为 3，`findWheelMounts` 在同一手臂末端结构段只收集前 3 个碎岩轮；超出的轮子不计入转速质量、不加入采样区，也不参与旋转同步。质量系数对超过 3 的数量按 3 封顶（`massFactor`），后续调用传入更多轮数也按 3 个计算。
- **挖掘速度**：上限 64 RPM 不变；1 / 2 / 3 个轮的质量系数为 1.0 / 1.5 / 2.0，空转每 tick 升速 3.2 / 2.133 / 1.6 RPM，升满约 20 / 30 / 40 tick；断电降速为升速的 2 倍。满速破坏速度仍为 `clamp(64 × 倍率 / 100, 0.01, 16) ÷ max(采样区有效方块数 / 50, 1)`，倍率 5 / 10 / 100 对应普通 / 有效 / 超有效标签。
- **可挖硬度**：没有硬度上限，也没有工具等级门槛；只要不是液体/空气、硬度不为 `-1`、不属于 Create 的不可破坏标签且具有碰撞箱即可挖，实际耗时按 Offroad 的 `进度 += 速度 / 硬度`、进度达到 10 破坏结算，硬度越高越慢。
- **验证**：新增 2 / 3 轮升速与超出轮数封顶断言、`MAX_WHEELS == 3` 断言。

## 0.0.58 — 移除方块时清理过滤配置（候选版）

- **手部武器弹药过滤**：手部方块被破坏或移除时，`WalkerHandBlock.onRemove` 立即清除核心 `WalkerWeaponState` 中该手位的 `AmmoFilter` 标记，并调用 `setChanged()` 标记核心保存。准星/实弹退回逻辑不变：玩家拆除时仍由 `onDestroyedByPlayer` 通过原有 `WalkerWeaponRefund` 退回武器、弹匣实弹与缓冲弹药；非玩家拆除时这些实物数据继续保留到原有恢复路径取回，只有过滤标记被移除，条目清空时整个手位条目一并删除。
- **CBC 炮座**：炮座方块被移除（`CannonMountBlockEntityMixin` 的 `remove` 钩子）或火炮被拆解（`disassemble` 钩子，包括扳手拆炮和方块破坏触发的原生拆解）时，移除核心 `WalkerWeaponState.Cannons` 中该炮位的整条配置（触发方式、瞄准来源、弹药过滤、发射药过滤），并递增 `cannonConfigRevision` 以通知协调器刷新站点。只清除该坐标，其他炮座不受影响；同位置之后装上的新炮不会继承旧配置。未加载区块不会触发 `remove` 钩子，因此重新加载世界不会误删。
- **采矿器挖掘过滤**：采矿器方块 `onRemove` 走 `WalkerEquipmentRules.unbindRemoved`，除清除安装位置外还清除 `MinerFilters` 中该槽位的全部过滤数据并递增 `minerConfigRevision`，正在运行的采矿器随即丢弃目标与进度；重新安装的采矿器从空过滤开始（`bindPlaced` 也会清理旧存档遗留的同槽过滤）。只清除被移除的槽位，其他已安装采矿器（如激光器）的过滤保持不变；`resolve` 会清理无安装位置且未加载的孤立过滤数据，但区块暂时未加载的已安装采矿器不会丢失过滤。
- **回退校验与边界**：`ArmamentCoordinator.tick` 对真实 Sable 步行机调用 `WalkerWeaponConfigCleanup.pruneMissing`：仅在位置已加载且该处已不是手部方块 / 存活的 CBC 炮座方块实体时清理对应配置，覆盖绕过方块钩子的结构编辑；合成测试用无 Sable 船体的核心不参与此回退，避免误删测试数据。
- **测试与验证**：`WalkerMinerGameTests` 更新为：移除露天采矿器后仅其 9 槽过滤从状态与 `MinerFilters` NBT 消失、采矿激光器过滤保留，重新安装后过滤为空；再次配置后验证核心 NBT 往返，并在两件都移除后确认 `MinerFilters` 为空。`WalkerHandGameTests` 在真实 Sable 步行机上验证移除手部方块后核心 `cbwWeaponState.Hands` 中该手位不含 `AmmoFilter` 且武器与缓冲弹药仍保留。`MountedCannonSableGameTests` 在真实 Sable 步行机上验证拆炮后与移除炮座方块后 `Cannons` 中该炮位配置被清除。JUnit `35/35`；清空测试世界后的完整 GameTest `157/157`（21.14 s）。

## 0.0.57 — 红石触发采矿激光器与露天采矿器（候选版）

- **两种采矿器方块装备**：新增 `combat_walker_mining_laser`（采矿激光器）与 `combat_walker_surface_miner`（露天采矿器），均为只能安装在已转换战斗步行机结构上的独立 `WalkerEquipmentSlot` 方块，每台每种最多一个；带独立 16×16 像素贴图、方块/物品模型、方块状态、掉落表、镐标签、创造标签、有序合成配方、中英文名称与悬浮提示。原始负载合计 `7 CPU / 14 PG`，仍由 `ArmamentCoordinator` 先于武器站预约。
- **数值表**：

  | 装备 | CPU | PG | 每次成功挖掘耗电 | 射程 | 过滤槽 | 最多同时挖掘 | 挖掘速度 | 挖掘等级 | 激光颜色 |
  |---|---:|---:|---:|---:|---:|---:|---:|---|---|
  | 采矿激光器 | 2 | 4 | 0.2 | 32 格 | 3 | 1 个方块 | 8（钻石工具级） | 可采远古残骸（钻石级） | 黄色 |
  | 露天采矿器 | 5 | 10 | 0.1 | 16 格 | 9 | 4 个方块 | 6（铁工具级） | 可采远古残骸（钻石级） | 蓝色 |

- **过滤槽与武器代理器 UI**：武器代理器末尾新增“采矿器过滤槽”区域，仅列出已安装的采矿器，分别提供 3 / 9 个幽灵过滤槽。左键用光标物品设置、右键或空手清空，不消耗物品；空槽不参与匹配，全部为空时不扫描也不挖掘。过滤物品同时匹配方块自身物品或其正常掉落物，便于直接放入钻石、远古残骸等产物设置采矿目标。原有 0..63 槽位索引不变，新增 64..66（激光）与 67..75（露天采矿器），总槽数 76。过滤槽内容以稀疏格式保存在 `WalkerWeaponState` 的 `MinerFilters` NBT，重载与拆装后保留；`MinerProxyLayoutPayload` 与打开菜单缓冲区尾部同步采矿器列表，兼容无尾部旧缓冲区。
- **采矿运行时**：`WalkerMinerRuntime` 在核心 tick 中运行，使用 `level.hasNeighborSignal` 检测采矿器方块六个相邻面的红石信号。按球形射程、距离与坐标排序选择最近的匹配方块，最多维持槽位规定的并发数；进度采用原版硬度公式 `toolSpeed / hardness / 30`，两件均以钻石工具判断采集等级，可采远古残骸与黑曜石。仅在方块实际被破坏时扣除整笔电量：电量不足不扣电、不破坏、不丢进度并逐 tick 重试；断电暂停进度并立即熄灭激光，恢复供电后继续有效目标。过滤配置变化会重置目标与进度；拆除方块、核心卸载或损毁会释放全部运行时状态。
- **产物输出与容错**：每个掉落物优先分配到武器代理器六个相邻面的容器，支持跨容器、跨槽位装入余量；容器满、部分满、代理器缺失或无容器时，未装入的余量通过 `Block.popResource` 掉落在被挖方块的原位置。不会把物品吞掉，也不会改掉落到代理器位置。
- **激光同步与渲染**：新增 `CombatWalkerMinerLaserPayload`，服务端在工作时向 96 格内的同维度玩家同步采矿器世界坐标原点、颜色（黄/蓝）与最多 4 个目标方块；客户端 `CombatWalkerMinerVisuals` / `CombatWalkerMinerRenderer` 在世界空间绘制亮芯 + 四条平行边线的激光，5 tick 未刷新自动过期，断电/失效立即清空。原点随 Sable 逻辑姿态每 tick 更新，步行机移动时激光跟随并重新校验射程。
- **验证**：新增 `WalkerMinerTest` 3 项 JUnit（数值表/负载、硬度进度与远古残骸 tick 数/可采等级、射程边界），JUnit 总计 `35/35`。新增 `WalkerMinerGameTests` 3 项 GameTest（方块注册与绑定/重复不叠负载/非步行机拒绝/7 CPU+14 PG/过滤槽菜单设置清空与拆装隐藏恢复/核心与过滤 NBT 往返/网络载荷与打开缓冲区/客户端槽位重排；采矿激光器空过滤不挖、远古残骸 112.5 tick 与 0.2 耗电、断电暂停续挖、0.1 电量不足原子失败与补电完成；露天采矿器 4 并发与 150 tick 速度、第 5 个接续、满箱与无容器原方块位置掉落、0.1 耗电）。完整 GameTest `157/157`（21.69 s）。
- **配方**：两件均为有序合成，薄板（`klaxium_sheet`）在上、驾驶控制件（`pilot_controls`）在下；采矿激光器为红石块分列左右、红石灯居中；露天采矿器为红石块分列左右、钻石镐居中。
- **边界**：未添加音效、粒子、采矿器专用 HUD 进度、无线红石直连或专用配置键位；目标仅扫描已加载区块，过滤只比较物品类型而不比较 NBT/组件；贴图、过滤槽界面排版与激光观感仍需实机确认。

## 0.0.56 — 护盾/装甲减伤增幅方块装备（候选版）

- **两种红石触发增幅器**：`combat_walker_adaptive_shield_amplifier`（自适应护盾增强器，CPU 2 / PG 1）开启时消耗 2 电量，使护盾受到的伤害降低 25%，持续 5 秒（100 tick）；`combat_walker_reactive_armor_amplifier`（反应式装甲增强器，CPU 1 / PG 1）开启时消耗 2 电量，使装甲受到的伤害降低 25%，持续 5 秒（100 tick）。
- **两种持续生效增幅器**：`combat_walker_self_tuning_shield_mask`（自调谐护盾遮罩，CPU 2 / PG 1）使护盾受到的伤害降低 10%；`combat_walker_voltage_nanofilm`（电压式纳米薄膜，CPU 1 / PG 1）使装甲受到的伤害降低 10%。两者无需红石信号、电量或冷却，只要方块仍物理安装在当前步行机上即生效。
- **红石周期规则**：红石增幅器在空闲且相邻面有红石信号时立即支付 2 电量并开启 100 tick 减伤窗口（与既有的“红石开启新循环、计时独立推进”语义一致）。窗口期间断电不会结束或缩短增益，也不影响已支付的这一轮；高频通断或重新通电不会提前再次扣电触发。窗口结束时若仍通电且电量足够，立即再支付 2 电量开启下一轮；若已断电则回到待机，重新通电后再开启。电量不足时不扣电、不获得增益，通电时下一 tick 重试。
- **减伤与乘算**：`WalkerDamageReduction` 按当前物理安装的增幅器计算护盾/装甲伤害倍率；红石增幅器只在其增益计时（`WalkerEquipmentState.cooldownTicks`）大于 0 时生效，常驻增幅器安装即生效。同类减伤乘算叠加：红石型 -25% 与常驻型 -10% 同时生效时倍率为 `0.75 × 0.90 = 0.675`（总减伤 32.5%），不是 35%。`CombatWalkerState.hurt(amount, shieldMultiplier, armorMultiplier)` 先对进入护盾层的伤害应用护盾倍率，溢出部分再应用装甲倍率后扣除装甲；护盾为 0 时装甲倍率直接作用于整次伤害；单参数 `hurt(amount)` 保持原行为。`WalkerCoreBlockEntityMixin.damageCombatWalker` 已接入该路径，覆盖爆炸、弹丸与近战。
- **方块、负载与持久化**：四件均为独立装备槽，只能安装在已转换的战斗步行机结构上，每台每种最多一个；重复放置被拒绝且不叠加负载；带独立 16×16 贴图、方块状态/模型、物品模型、掉落表、镐标签、创造标签、合成配方、中英文名称与悬浮提示。仅四种增幅器原始负载合计 6 CPU / 4 PG，仍由协调器先于武器站预约。红石增幅器的 100 tick 计时复用 `WalkerEquipmentState` 的按槽位存储与核心 NBT 持久化；拆除或替换方块清除对应计时并立即移除减伤。既有 8 个槽位的 NBT 键不变。
- **配方**：四件均为有序合成，薄板（`klaxium_sheet`）在上、驾驶控制件（`pilot_controls`）在下；自适应护盾增强器为红石块分列左右、钻石居中；反应式装甲增强器为红石块分列左右、铁锭居中；自调谐护盾遮罩为青金石块分列左右、钻石居中；电压式纳米薄膜为铜块分列左右、铁锭居中。
- **验证**：新增 `WalkerDamageAmplifierTest` 8 项 JUnit（数值表、红石护盾/装甲 100 tick 周期与断电续行、续费与待机、电量不足原子失败、被动常驻、乘算、分池承伤与溢出裁剪、NBT 持久化/拆除清除），JUnit 总计 `32/32`。新增 `WalkerAmplifierGameTests` 3 项 GameTest（四件绑定/重复不叠负载/非步行机拒绝/6 CPU+4 PG/核心 NBT 往返/逐件释放；真实红石驱动护盾增幅器及断电保护、窗口末 tick、通电续费、断电结束；真实 `damageCombatWalker` 乘算 0.675、溢出装甲与窗口失效后的被动 10%）。完整 GameTest `154/154`（21.62 s）。
- **边界**：未添加减伤状态的客户端 HUD 倒计时、音效/粒子或无线红石频道直连；增幅器不改变原有环境伤害免疫规则。贴图与游戏内观感仍需实机确认。

## 0.0.55 — 红石驱动的护盾回充与装甲维修方块装备（候选版）

- **六种方块装备**：新增 `combat_walker_small_shield_recharger`（小型护盾回充增量器）、`combat_walker_medium_shield_recharger`（中型护盾回充增量器）、`combat_walker_large_shield_recharger`（大型护盾回充增量器）、`combat_walker_small_armor_repairer`（小型装甲维修器）、`combat_walker_medium_armor_repairer`（中型装甲维修器）、`combat_walker_large_armor_repairer`（大型装甲维修器）。六件都是独立的 `WalkerEquipmentSlot`，只能安装在已转换的战斗步行机结构上，每台每种最多一个；重复放置被拒绝且不叠加负载；均为完整方块物品，带独立 16×16 像素贴图、模型/方块状态、掉落表、镐标签、创造标签与中英文名称/悬浮提示。
- **数值表**：

  | 装备 | CPU | PG | 每轮耗电 | 每轮回复 | 冷却 |
  |---|---:|---:|---:|---:|---:|
  | 小型护盾回充增量器 | 5 | 2 | 2 | 护盾 +2 | 40 tick（2 秒） |
  | 中型护盾回充增量器 | 10 | 4 | 4 | 护盾 +5 | 40 tick（2 秒） |
  | 大型护盾回充增量器 | 15 | 6 | 7 | 护盾 +10 | 40 tick（2 秒） |
  | 小型装甲维修器 | 2 | 5 | 2 | 装甲 +2 | 40 tick（2 秒） |
  | 中型装甲维修器 | 4 | 10 | 4 | 装甲 +5 | 40 tick（2 秒） |
  | 大型装甲维修器 | 6 | 15 | 7 | 装甲 +10 | 40 tick（2 秒） |

- **红石与循环规则（修订）**：`WalkerHealthEquipmentRuntime` 每服务端 tick 对已安装且位置有效的六种方块读取 `level.hasNeighborSignal(pos)`。红石只决定是否开启新循环，冷却回合每 tick 独立推进：护盾回充增量器在冷却就绪且通电时立即消耗电量、回复护盾并进入 40 tick 冷却；冷却归零时只有仍通电才开启下一轮，否则保持待机。装甲维修器在空闲且通电时进入 40 tick 冷却，冷却结束的那一 tick 无论红石是否仍亮都照常完成本轮耗电与装甲维修；若当时已断电则回到待机，不开启下一轮，只有通电时才直接开始下一轮冷却。断电或高频重新通电不会重置/缩短冷却，也不会取消已进入蓄力的这一轮装甲维修。**护盾或装甲已满时仍支付整轮电量并进入/完成冷却循环，溢出回复量裁剪到上限**；电量不足时不回复、不扣电、不产生部分效果（通电的护盾下一 tick 重试，通电的装甲下一轮冷却结束时重试）；已损毁步行机不会复活或恢复。耗电使用既有 `CombatWalkerState.capacitance`，回复/耗电只在同一次结算中同时发生。
- **负载与持久化**：`WalkerEquipmentSlot` 现在按槽位保存 CPU、PG、耗电、回复量和效果类型，`loadRequirement()` 为唯一来源；`WalkerEquipmentRules.Snapshot` 改为覆盖全部八个装备槽位的不可变位置映射并按已解析槽位求和，`ArmamentCoordinator` 继续先预约装备负载再准入武器站（六种全装为 42 CPU / 42 PG；仅装备无武器时也会创建空武器状态占位）。`WalkerEquipmentState` 以各槽位稳定的位置键/冷却键保存到核心 `cbwEquipmentState`，旧雷达与辅锁位置键不变；拆除或替换某方块只清除该槽位位置与冷却并释放其负载。`WalkerCoreBlockEntityMixin` 在协调器 tick 后调用装备运行器，并在属性同步判断中加入装甲变化。
- **测试与夹具**：新增 `WalkerHealthEquipmentTest` 9 项 JUnit，覆盖六件数值、护盾/装甲各自周期与精确 40 tick 间隔、满值仍耗电并进入/继续冷却、电量不足原子失败、裁剪、损毁、断电不重置冷却且装甲完成本轮维修、高频通断电不缩短冷却/不重置蓄力、八槽位位置+冷却 NBT 往返与移除清理；JUnit 总计 `24/24`。新增 `WalkerHealthEquipmentGameTests` 3 项 GameTest，覆盖六种方块绑定/重复/非步行机放置拒绝/总负载 42+42/核心 NBT 往返/逐件释放，真实红石方块驱动护盾立即回充、断电后冷却继续且重新通电不能提前回充、满护盾仍耗电进入冷却，小型装甲维修器在断电期间仍完成本轮 40 tick 蓄力与结算、断电后不开启下一轮；真实 Sable 船体测试追加小型护盾回充方块的 `onPlace/onRemove` 与 5/2 负载释放。完整 GameTest `151/151`（20.73 s）。
- **测试夹具修正**：`main` 新增的 `WalkerControlPayloadMixin` 要求只有已就座驾驶员可驱动控制椅，但 `ChairGameTests` 仍用未就座的 `FakePlayer` 断言载荷到达椅子；测试改为断言未就座载荷被拒绝（`keys == 0`），未放宽生产权限门禁。
- **边界**：本次语义为“红石开启新循环、已开始的冷却/装甲维修独立完成”；未实现上升沿单次触发、装备专用 GUI/音效或无线频道直连逻辑。方块贴图与游戏内观感、真实客户端按键/同步仍待实机确认。

## 0.0.54 — 火控控制器改为步行机安装方块（候选版）

- **改为方块**：`雷达控制器` 与 `辅助锁定控制器` 从 0.0.53 的控制器界面装备物品改为可安装在战斗步行机结构上的功能方块：`combat_walker_radar_controller`、`combat_walker_auxiliary_lock_controller`。新增 `CombatWalkerEquipmentBlock`、`CombatWalkerEquipmentBlockItem`，方块带 `FACING`、完整方块模型/方块状态、物品模型、掉落表、镐挖掘标签与两套有序合成配方（雷达：薄板 + 红石块 + 侦测器 + 驾驶控制件；辅控：薄板 + 标靶 + 望远镜 + 驾驶控制件）；方块物品仅可放置在已转换的战斗步行机结构上，每台步行机每种只能安装一个。
- **移除物品装备页**：删除 `WalkerEquipmentItem`、旧 `radar_controller`/`auxiliary_lock_controller` 物品注册与模型；`CombatWalkerControllerMenu` 与 `CombatWalkerControllerScreen` 恢复三页（属性/配置/核心）与 37 槽布局（0 核心、1..36 玩家物品栏）。0.0.53 的 `Items` 装备 NBT 被忽略，旧物品堆叠不再生效；玩家需在步行机上放置控制器方块。
- **方块绑定与持久化**：`WalkerEquipmentState` 改为缓存两个方块坐标（NBT `RadarControllerPos` / `AuxiliaryLockControllerPos`，仍挂在核心 `cbwEquipmentState`）；控制器方块 `onPlace` 服务端调用 `WalkerEquipmentRules.bindPlaced`，`onRemove` 调用 `unbindRemoved`；`WalkerEquipmentRules.resolve` 每 tick 校验缓存坐标确实是匹配控制器方块并归属于当前步行机（Sable 船体或紧贴船体表面），不匹配则清除绑定，无需全船扫描。`bindPlaced` 保留已有效的同槽控制器，命令放置的重复方块不叠加负载。
- **网络与门禁接口适配**：`CombatWalkerAimPayload.applyAim` 新增核心参数，`PilotAuthority.applyAim` 传入实际 `pilot.core()`；`PilotAuthority.applyChairAimMode/cycleRadarMode`、`CombatWalkerAssistAimPayload.forChair/tick` 均改为按当前步行机核心解析物理控制器方块；`ArmamentCoordinator` 每 tick 取得一次 `WalkerEquipmentRules.Snapshot`，用其能力布尔与 `snapshot.load()`（每件 5 CPU / 2 PG）先于武器站预约负载；仅安装方块且尚无武器状态时也会创建空武器状态运行协调器。B/N 键动作栏提示改为要求安装对应控制器方块。
- **保留行为**：雷达 HUD 左上角角度/右上角半径角标、64/48/32 格三档、N 键扫描范围切换、辅助瞄准 B 键服务端权威请求与拆除后自动关闭辅瞄均保留；缺装雷达控制器方块时不扫描/无 HUD/无自律分配/不能开火，缺装辅助锁定控制器方块时无法启用辅瞄。方块破坏/拆除后下一次协调 tick 即清除能力并释放 5/2 负载。
- 验证：NeoForge `21.1.248` 离线构建通过；依赖校验 `25/25`；JUnit `15/15`；清空 `run/world` 后完整 GameTest `147/147`（33.78 s）。重写后的 `WalkerEquipmentGameTests` 2 项覆盖方块/物品注册与朝向、非战斗步行机放置拒绝、重复方块不叠加、核心 NBT 往返与旧物品 NBT 忽略、错误方块清理、拆除释放，以及真实 Sable 船体上 `onPlace/onRemove` 绑定和协调器无武器状态先预约 5/2→10/4→5/2→0；`RadarRuntimeGameTests` 6 项与既有自律/辅瞄/权限/真实装配用例全部改用并验证方块控制器。新方块实机外观、放置交互、HUD 角标清晰度与 B/N 键提示仍需游戏客户端确认。

## 0.0.53 — 雷达 HUD 角标与火控控制器装备（候选版）

> 注：0.0.53 的“控制器物品 + 装备页”方案已在 `0.0.54` 替换为步行机安装方块；以下保留历史记录，HUD 角标部分继续有效。

- **雷达 HUD 角标**：`WalkerRadarHud` 在雷达指示器**左上角**画当前扫描角度（如 `120°`），**右上角**画当前扫描半径（中文 `64格`、英文 `64m`），颜色直接复用雷达外环 `0xE64BD67A`；不画背景框，不加“角度/半径”说明文字。角标随 120°/180°/360° 与 64/48/32 格档位即时更新，HUD 无雷达快照时整体清除。
- **两件控制器物品**：新增 `WalkerEquipmentSlot`、`WalkerEquipmentItem`、`WalkerEquipmentState`、`WalkerEquipmentRules` 与注册项 `radar_controller`（雷达控制器）和 `auxiliary_lock_controller`（辅助锁定控制器），均叠放上限 1、加入 Let It Walk 创造模式标签，带物品模型（指南针/望远镜材质）与中英文名称/用途/缺失后果/负载提示。与既有核心一致，暂未新增生存合成配方。
- **控制器“装备”页**：控制器 GUI 由三页扩为四页（页签宽度 117、间距 2，长标签自动缩放）；“装备”页上方并排两张设备卡片、下方为玩家物品栏。两个专用槽位只接受各自匹配的控制器、每槽仅一件，支持放入/取出与 Shift 点击转移；`CombatWalkerControllerMenu` 槽位调整为 0=核心、1=雷达控制器、2=辅助锁定控制器、3..38=玩家物品栏共 39 槽。装备存于步行机核心 NBT `cbwEquipmentState`，随核心保存/读取，卸载或换核心仍保留。
- **CPU/PG 预约**：每件控制器固定占用 **CPU 5 / 能量栅格 2**（`WalkerEquipmentSlot.CPU_LOAD/POWER_GRID_LOAD`，不耗电、不产热）。`LoadAdmission.evaluateReserving` 先计入已安装控制器，再用剩余预算贪心准入武器站；`ArmamentCoordinator` 将装备与站点合计写入 `CombatWalkerState.setLoadReservations`，并在仅有装备、尚无武器状态时也创建空武器状态运行协调器，保证负载持续生效。默认 10 CPU 下两件控制器（10 CPU / 4 PG）占满 CPU，令额外 1/1 站点无法准入；标准核心 20/20 可同时承载两件控制器与既有武器。
- **雷达缺装门禁**：`ArmamentCoordinator` 仅在有雷达控制器时扫描雷达、生成 HUD 快照并允许自律站点参与分配；无设备时 `clearRadar()`、`participants.clear()`、分配器清空，站点没有目标且不能开火。未装备时 `PilotAuthority.cycleRadarMode` 拒绝切档并发送动作栏提示；雷达观测与 HUD 协议字段不变。
- **辅助瞄准缺装门禁**：`PilotAuthority.applyChairAimMode` 启用前必须解析到已安装辅助锁定控制器的战斗步行机，否则拒绝、保持/复位椅内辅瞄为关并提示；`CombatWalkerAimPayload.applyAim` 与协调器同样复核，移除设备立即关闭 `assistAimEnabled`、清除辅助状态和锁定框并停止 HUD 辅瞄显示（`CombatWalkerAssistAimPayload.forChair` 返回 inactive）。控制椅 B 键改为纯请求，由服务端广播状态与动作栏消息，不再本地抢先切换；主控玩家在座时 `tick` 会自动清理缺失控制器下遗留的椅子辅瞄开关，重装不会静默恢复。
- **现有来源边界**：`AimSource` 仍是 `FOLLOW_MOUSE` 与 `AUTONOMOUS`，尚无“雷达锁定”来源；所有雷达功能（扫描、HUD、自律雷达准入及未来雷达锁定入口）统一受雷达控制器门禁约束。旧存档/旧步行机默认无控制器，需要在新“装备”页安装后才能显示雷达和使用辅瞄。
- 验证：NeoForge `21.1.248` 离线构建通过；依赖校验 `25/25`；JUnit `15/15`；清空 `run/world` 后完整 GameTest `147/147`（34.34 s）。`RadarRuntimeGameTests` 新增 2 项（缺装无扫描/HUD/自律分配且安装后 5/2、两设备 10/4 优先于站点且移除后释放）；新增 `WalkerEquipmentGameTests` 2 项（槽位匹配/负载/核心 NBT 往返与畸形清理；控制器菜单 39 槽和 Shift 点击）。既有自律、辅瞄、权限与真实装配用例补充对应装备夹具并通过。客户端实际图标、四页签/装备页排版、HUD 角标可读性与 B/N 键实机提示仍需在游戏中确认。

## 0.0.52 — 雷达扫描范围档位与 HUD 放大（候选版）

- 新增 `RadarMode` 三档扫描范围：**120° / 64 格（1.0×）→ 180° / 48 格（0.75×）→ 360° / 32 格（0.5×）**，每次扫描间隔仍为 5 tick、最大航迹仍为 16。档位保存在步行机核心的 `WalkerWeaponState`（NBT `RadarMode`，稳定名称 `fov_120/fov_180/fov_360`）；旧存档缺省回落到 120°/64 格，不改变既有存档行为。
- 控制椅键盘新增可改键功能 `PilotFunction.RADAR_RANGE`（中文“雷达扫描范围切换”，英文“Radar scan range cycle”），默认绑定 **N** 键；旧 `letitwalk_combat_walkers_keymap.json` 升级到版本 8，仅当 N 未被占用且尚未分配该功能时自动补绑，之后可在控制椅键盘界面任意改键。功能列表由 35 项增至 36 项，仍以两列 18 行完整显示。
- 新增 `ControlChairRadarModePayload`（客户端→服务端）：实际就座于目标控制椅的驾驶员按下按键后，由 `PilotAuthority.cycleRadarMode` 在服务端按 120→180→360→120 循环当前步行机的雷达档位、写入核心并同步 HUD；非就座者的请求被拒绝。动作栏提示显示新角度与半径；切换档位会立即清空旧雷达快照/预测接触并触发下一协调器 tick 重新扫描，旧档位的目标不会沿用到新档位。
- 雷达 HUD 指示器在保持**电容条位置和尺寸不变**的前提下整体放大约 1/3：目标直径由 48 像素增至 **64 像素**（48×4/3），仍紧贴电容条左侧并改为底部对齐容量条；极窄 GUI 宽度时只收缩到电容条左侧可用宽度，避免越界或遮挡电容条。外环、扫描扇区线、归一化接触点随当前 120°/180°/360° 档位与 64/48/32 格半径联动；所有模式共用现有有界 `CombatWalkerRadarHudPayload`（范围、张角已随快照下发），未新增实体 UUID 或每 tick 发包。
- 未新增“雷达索敌”瞄准来源、导弹、锁定槽或增幅设备；本次档位切换只改变雷达探测半径与前向张角，不改变各武器已经独立执行的射程、视线、保险、触发与准入规则。
- 验证：NeoForge `21.1.248` 离线构建通过；依赖校验 `25/25`；JUnit `15/15`（`RadarCapabilityTest` 新增三档角度/半径/循环/序列化回环）；清空 `run/world` 后完整 GameTest `143/143`（43.30 s）。`RadarRuntimeGameTests` 新增档位切换用例：默认 120°/64 格、切到 180° 后立即以 48 格重扫、切到 360° 后立即以 32 格重扫，核心武器状态 NBT 往返保留档位且旧存档默认 120°；`PilotAuthorityGameTests` 追加非就座者不能切换档位的检查。客户端 N 键实际按键、动作栏文字和 64 像素雷达排版仍需进游戏实机确认。

## 0.0.51 — 战斗步行机雷达基础版（候选版）

- 新增每台步行机共享的服务端雷达传感器：默认 **64 格球形半径、前向 120° 总张角（左右各 60°）、每 5 tick 扫描一次、最多 16 个航迹**。原点与水平前向取 Sable `logicalPose` 转换后的外壳/核心朝向；按球面距离、水平方位角和既有 `EngagementPolicy` 敌我识别过滤。扫描仅做一次有界候选查询，不按炮塔重复扫描、不加载区块；探测本身不做视线遮挡，目标在掩体后仍可成为雷达接触，武器开火前仍由站点检查实际炮口视线。
- 新增 `RadarCapability`、`RadarGeometry`、`RadarSensor`、`RadarScan`、`RadarHudSnapshot` 等中立火控类型。雷达观测只把当轮看到的目标写入共享航迹表，**不调用表级 `endScan`**，因此准星辅瞄在雷达扇区外自己锁定的航迹不会被雷达误判为丢失；雷达资格单独保存在本轮 `RadarScan` 中，预测航迹不具开火资格。
- 自律开火接入雷达门禁：原 128 格全向环视扫描由共享雷达检查取代；分配器只收到“本轮雷达实际观测且当前仍在包络内”的航迹，站点 tick 前还会按步行机当前姿态复核。对普通生物与玩家读取其实时世界位置，在两次扫描之间目标移出扇区/超距也会立即失去分配，不发射新请求；已经出膛的弹丸不回收。跟随鼠标的 CBC 炮座、手部武器与准星辅瞄不受雷达范围限制，原保险、触发、资源准入、射界、视线、弹道和弹药门禁全部保留。
- 控制椅 HUD 新增绿色雷达指示器：**放在电容条左侧，电容条位置与尺寸完全不变**。前向朝上，绿色圆环与当前扫描扇区标记扫描范围；本轮观测到的可交战目标是实心红点，预测/即将过期的航迹是暗红小点。客户端按当前机体朝向与快照朝向的差值实时旋转接触点，不需要每 tick 发包。
- 新增独立 `CombatWalkerRadarHudPayload`（服务端→客户端，会话代次 + 变化发送）：仅包含范围、张角、快照机体朝向和最多 16 个归一化“前/右”坐标、类别、观测标记，不含实体 UUID；离座、切座、断线、切维度或失效椅子时清理缓存，客户端 HUD 清除。未扩大既有生命/护盾/武装 HUD 包的字段。
- 兼容性与行为变化：自律机炮的索敌范围从旧的 64 格全向约束变为 64 格前向 120°；现有真实装配自律用例的步行机改为朝西以与西向炮架和目标位于同一扇区，旧行为测试全部回归。既有 `AimSource` 只有“跟随鼠标/自律索敌”，本次不新增“雷达索敌”枚举、导弹、四联发射器、锁定槽或增幅设备；后续雷达锁定/导弹设计仍按架构共识第 4.4、13.3、14.5 节的探测/锁定/发射/制导分离边界推进。
- 验证：NeoForge `21.1.248` 离线构建通过；依赖校验 `25/25`；JUnit `14/14`（新增 `RadarCapabilityTest` 3 项）；清空 `run/world` 后完整 GameTest `142/142`（31.59 s）。新增 `RadarRuntimeGameTests`：前向扇区过滤、自律分配要求雷达且目标即时移出扇区失去分配、雷达观测不使准星航迹丢失；新增 `RadarHudPayloadGameTests`：快照编码往返、16 条上限、inactive 清理、会话代次重发；真实装配自律机炮全部通过。客户端雷达 HUD 的实际排版与观感仍需在游戏客户端内确认。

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
