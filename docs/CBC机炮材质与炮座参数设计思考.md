# CBC 机炮材质与战斗步行机炮座参数设计思考（CBC 5.11.7 / MC 1.21.1）

> 状态：**设计思考稿，尚未实施。** 本文不改变 0.0.50 的任何行为或数值；所有系数、衍生型和数值表仅用于说明取舍，不是最终平衡方案。
>
> 研究起点：`main` 的 `6f59ba4`；研究分支：`research/cbc-mount-variants`。
>
> 基线事实来源：实际加载的 `createbigcannons-5.11.7+mc.1.21.1.jar` 反编译源码、CBC 数据文件与本模组现有代码。机炮材质的逐节原始数据与完整射程推导见同目录的 [CBC机炮材质性能对比.md](CBC机炮材质性能对比.md)。

## 1. 目标与核心判断

希望丰富战斗步行机的配装选择，有两个可以叠加的方向：

1. **底座本身有不同性能**：做成不同档位 / 定位的步行机专用火炮底座，例如基础型、远程高膛压型、重稳型、轻量型。
2. **放大不同材质机炮在步行机底座上的差异**：让铸铁、青铜、钢不再只在“寿命和后坐力”上有区别；通过底座参数作用到材质原始属性上，使不同材质吃到不同收益，出现“哪种炮配哪种底座更合适”的选择。

核心思路不是分别给每种材质和每个底座手写特例，而是：

```text
底座参数档案（倍率 / 加成 / 负载 / 附加约束）
        ×
CBC 材质原始属性（baseSpeed、maxSpeedIncreases、projectileLifetime、baseRecoil …）
        =
该底座上的“生效属性”，只对属于本模组底座的炮生效
```

这样既不需要改 CBC 注册表中的全局材质，也能自动覆盖附属模组新增的机炮材质。

另一个独立但相关的架构目标是：制作真正属于本模组的战斗步行机专用火炮底座，把目前挂在原版 CBC 炮座上的步行机特化实现完整迁移到新底座。这样原版 CBC 炮座恢复原版行为，新底座以后可以独立拆分机制、扩展衍生型和承载参数档案。

## 2. CBC 机炮材质基线

### 2.1 三种注册材质

CBC 只注册了 `cast_iron`、`bronze`、`steel` 三种机炮材质，默认属性硬编码在 `CBCAutocannonMaterials`，数据包虽然存在示例文件，但示例命名空间未注册，不能直接覆盖实际材质。

| 属性 | 铸铁 `cast_iron` | 青铜 `bronze` | 钢 `steel` | 说明 |
|---|---:|---:|---:|---|
| `maxBarrelLength` | 3 | 5 | 7 | 炮闩后的安全节数上限 |
| `weight` | 1.5 | 1.0 | 2.5 | 每方块重量，影响应力等 |
| `baseSpread` | 2.0 | 2.5 | 3.0 | 基础散布参数 |
| `spreadReductionPerBarrel` | 1.5 | 2.0 | 1.5 | 每节减少的散布 |
| `baseSpeed` | 5.0 | 3.0 | 3.0 | 基础初速，格/刻 |
| `speedIncreasePerBarrel` | 2.0 | 1.5 | 1.5 | 每节增加的初速，格/刻 |
| `maxSpeedIncreases` | 2 | 3 | 4 | 初速最多吃几节加成 |
| `projectileLifetime` | 11 | 25 | 60 | 弹丸寿命，刻 |
| `baseRecoil` | 1.0 | 2.0 | 3.0 | 基础后坐 |

这里 **k = 炮闩之后连续可用、可装弹的节数**，包含炮管和复进簧；炮闩本身不计。合法机炮至少 k = 1。三种材质在各自合法管长内：

```text
speed(k) = baseSpeed + speedIncreasePerBarrel × min(k, maxSpeedIncreases)
spread(k) = max(0, baseSpread - spreadReductionPerBarrel × k)
lifetime  = projectileLifetime（固定，不随 k 变化）
```

| 材质 | 满性能所需 k | 安全上限 k | 满配合法管长初速 | 寿命 | 基础后坐 | 满配合法管长下的重 |
|---|---:|---:|---:|---:|---:|---:|
| 铸铁 | 2 | 3 | 9.0 格/刻（180 m/s） | 11 刻（0.55 s） | 1.0 | 4.5 |
| 青铜 | 3 | 5 | 7.5 格/刻（150 m/s） | 25 刻（1.25 s） | 2.0 | 4.0 |
| 钢 | 4 | 7 | 9.0 格/刻（180 m/s） | 60 刻（3 s） | 3.0 | 12.5 |

补充事实：

- 三种材质的散布都在 k ≥ 2 时归零。也就是说满性能之后，继续加管只增加重量（或超出安全上限后触发故障），不增加初速和精度。
- 铸铁短管爆发、重量居中、后坐最小，但寿命最短；青铜最轻、最灵活、寿命居中，但满速最低；钢最重、后坐最大，但寿命压倒性领先，满性能初速与铸铁相同。
- 单发伤害、穿深、射速不是材质决定的，而是弹种和炮闩决定；材质通过初速影响弹丸动量，进而影响方块穿透 / 破坏与击退表现。
- 单发伤害无直接材质加成，但速度越高，飞行轨迹越平、到达时间越短、动量越大；底座改初速会连带动量相关效果，不能只按“有效射程数字”理解。
- 物理后坐只在炮座位于 Sable 物理 SubLevel 时有实际效果：CBC 默认 `onRecoil` 经 `SableCompat.recoilCannon` 施加力，再乘 CBC 配置的 `sableRecoilMultiplier`（本机 40.0）。普通世界中的炮座没有可见物理后坐。CBC 机炮还先乘 `autocannonRecoilScale`（本机 0.5）。

### 2.2 当前本模组火控的接入点

本模组火控目前按材质原始属性实时计算：

- [CbcCannonHeadClassifier.java](../src/main/java/com/combatwalkers/armament/compat/createbigcannons/CbcCannonHeadClassifier.java)：`autocannonLeadSpeed`（约 299 行）按材质公式及 `autocannonBarrelTravelled` 算提前量速度，`Head` 携带 `materialId` 和节数。
- [CbcCannonMountStation.java](../src/main/java/com/combatwalkers/armament/compat/createbigcannons/CbcCannonMountStation.java#L475-L527)：机炮开火前重新读取材质属性，算 `speed`、`lifetime`、`maxRange`，并以 `CbcBallisticsCache.resolve` + `BallisticSolver.solve` 解算；约 757 行还有一处自律重算。
- 同文件约 234 行：`autonomousEngagementRange(speed, lifetime) = min(64, speed × lifetime)`，`MAX_AUTONOMOUS_ENGAGEMENT_RANGE = 64.0`。**目前三种材质任意合法配置的 `speed × lifetime` 都超过 64，所以自律距离门限实际上恒为 64，材质差异被这个上限遮住了。**
- [LoadAdmission.java](../src/main/java/com/combatwalkers/armament/runtime/LoadAdmission.java)：按站点顺序做 CPU / PowerGrid 容量准入，超出容量的站点不占资源也不允许开火。站点当前负载来自 `head.load()`（机炮按 CBC `barrelTravelled` 计 CPU/PG，大炮按管长计），尚无底座附加负载。

结论：只要底座的生效值与 CBC 实际发射值一致，火控解算也应切换到同一套生效值；如果不同步，辅助瞄准 / 提前量会按错误的初速与寿命解算。若只改我方火控而不改 CBC 真实弹道，则玩家手动开火不会体现参数变化，属于另一条不完整的路线。

## 3. 底座作为第二个配装维度

### 3.1 原则

1. **不改 CBC 全局材质注册表。** 不修改 `AutocannonMaterial.properties()` 返回的记录，不把材质的 `baseSpeed` / `baseRecoil` 等字段全局覆盖；否则普通 CBC 炮座、其他模组炮座以及已有存档都会被一起改掉。
2. **只在开火 / 后坐生效瞬间计算局部有效值。** 当且仅当炮的控制器属于本模组底座（或属于指定底座衍生型）时套用该底座档案；普通 CBC 炮座保持原版数值。
3. **作用到原始属性输入，而不只是把最终结果统一乘一个数。** 单纯乘最终初速只会等比放大；加大 `maxSpeedIncreases`、改变基础值 / 每节增速等，才能让不同材质的参数结构产生不同收益。
4. **使用 CBC 的属性公式，不另起一套独立弹道。** 底座档案产出“生效的 CBC 属性”，再交给 CBC 原版 `fireShot` 执行；这样音效、故障判定、装填、炮闩机制保持原样。
5. **第一版不改失败机制和动力机制。** 不碰 `maxBarrelLength`、`weight`、焊接字段、射速 / 装填逻辑。
6. **配置与代码分离。** 每个底座一个数据包 JSON 档案，新衍生型优先是“新方块 + 新档案”，不再写新的逐材质硬编码分支。

### 3.2 可用的性能通道

| 通道 | 玩法效果 | 对 CBC 的作用位置 | 首版建议 |
|---|---|---|---|
| 机炮 `baseSpread`、`spreadReductionPerBarrel` | 精度型 / 稳定型底座，连发落点取舍 | `MountedAutocannonContraption#fireShot` 的散布输入 | 优先做，风险最低 |
| 后坐力系数 | 重稳型降低后坐、轻量型提高后坐 | 底座 BE 覆盖 `onRecoil`，乘最终后坐力 | 优先做，可包含弹种附加后坐 |
| 机炮 `projectileLifetime` | 远程型延长飞行时间，近战型缩短 | `fireShot` 内 `projectile.setLifetime` 参数 | 第二优先，须同步火控与区块加载风险 |
| 机炮 `baseSpeed`、`speedIncreasePerBarrel`、`maxSpeedIncreases` | 高膛压型提升弹道平直度、提前量与有效射程 | `fireShot` 读取材质属性处套生效值 | 第二优先，只做有限正数 |
| 大炮速度、散布倍率 | 大炮底座同样有性能差异 | `MountedBigCannonContraption#fireShot` 的 `projectile.shoot` 速度 / 散布参数 | 后续追加，只缩放射速参数，不改装药语义 |
| 俯仰 / 俯角射界 | 远程型或重稳型可以限制射界；近战型可扩大某些方向 | CBC 原生 `cannon_mounts` JSON + 自建 BE 类型序列化器 | 可直接用 CBC 已有机制 |
| CPU / PowerGrid 附加负载 | 高性能底座占更多容量，和步行机预算形成配装取舍 | 本模组 `LoadRequirement` / `LoadAdmission` | 与档案一起设计 |

射速、装填、炮闩档位、故障判定第一版都不作为旋钮。

## 4. 参数作用模型

### 4.1 机炮生效属性（建议模型）

对装配在本模组某型号底座上的机炮，设底座档案提供一组系数和加成。以下只是形式化表达，不是最终字段命名或公式定案：

```text
speed_eff(k)    = clamp(
                    baseSpeed × speedMul
                    + speedIncreasePerBarrel × speedIncreaseMul
                      × min(k, maxSpeedIncreases + maxSpeedIncreasesAdd),
                    MIN_SPEED, MAX_SPEED)

spread_eff(k)   = max(0, baseSpread × spreadMul - spreadReductionPerBarrel × spreadReductionMul × k)

lifetime_eff    = normalizePositiveInt(projectileLifetime × lifetimeMul)
recoil_eff      = 最终 controller.onRecoil 力 × recoilMul（或等效覆盖）
```

注意点：

- 所有倍率必须保证结果为有限正数并钳制在合理区间；`maxSpeedIncreasesAdd` 建议为小整数。不能让速度为 0、负数、无穷大或每刻跨越异常远的距离。
- `projectileLifetime` 在 CBC 中是整数刻，上文理论示例里的 16.5、37.5 刻落地时必须取整；具体 `round` 还是 `ceil` 需在实现时确定并写入测试，避免展示值和实际值不一致。
- 散布参数不是角度，归零后继续做负值没有意义，因此用 `max(0, …)`。
- 公式作用在材质原始属性上，所以未来附属模组注册的机炮材质也会按自己的基础属性自动参与。
- 如果底座只想“按比例增强”，倍率已经足够；如果要**放大材质差异**，应优先使用 `maxSpeedIncreasesAdd` 这类与材质结构发生交互的参数，而不是只调 `speedMul`。

### 4.2 大炮与后坐

**大炮**：`MountedBigCannonContraption#fireShot` 把 `propelCtx.chargesUsed` 作为速度传给 `projectile.shoot(...)`，后坐是 `propelCtx.recoil + projectile.addedRecoil()` 后交给 `controller.onRecoil`。建议只在 `shoot` 的速度参数上乘底座速度系数、在散布参数上乘散布系数，**不要修改 `chargesUsed` 本身**，因为它还关系到 `setChargePower`、引信及 `getMaxSafeCharges` 等语义。大炮没有 CBC 机炮式的 `projectileLifetime` 字段，若以后需要给大炮加射程硬上限，需要单独设计，不能假装复用机炮 lifetime。

**后坐**：最干净的做法是新底座 BE 覆盖 `onRecoil(Vec3 force, Vec3 point, AbstractContraptionEntity cannon)`，乘上该底座的后坐倍率，再调用 CBC 默认实现。这样：

- 不需要改动 CBC 材质读取；
- 自动包含弹种附加后坐；
- 手动开火、红石开火、站点授权开火、机炮与大炮都会经过；
- CBC 全局倍率（如 `autocannonRecoilScale`、`sableRecoilMultiplier`）仍在我们的系数之上继续生效；
- 普通世界没有 Sable 子空间时仍然没有可见物理后坐，这是 CBC 既有边界。

若需要按材质差异做后坐，最终力里的 `baseRecoil` 部分已经被材质决定，我们只对“该底座上的最终力”再乘系数。不要为了后坐去改全局 `baseRecoil`。

### 4.3 放大材质差异的示例

以下数字只是演示，不是定稿平衡值：

| 底座方向 | 示例档案 | 铸铁结果 | 青铜结果 | 钢结果 | 取舍 |
|---|---|---|---|---|---|
| 长程型 | `projectileLifetime × 1.5` | 11 → 16.5 刻（取整待定） | 25 → 37.5 刻 | 60 → 90 刻 | 钢获得最大的绝对射程增益，强化远程专精；需要更高 CPU/PG，且要处理区块加载与 64 格自律上限 |
| 高膛压 / 长管型 | `maxSpeedIncreases + 3` | 满配合法 k=3：`5 + 3×2 = 11.0` | 满配合法 k=5：`3 + 5×1.5 = 10.5` | 满配合法 k=7：`3 + 7×1.5 = 13.5` | 长管价值放大，钢对铸铁拉开领先；但高初速会连带动量、命中与性能开销 |
| 重稳型 | 后坐 `×0.5` | 最终后坐减半 | 减半 | 减半 | 钢原始后坐大，减半收益也大；可用高 CPU/PG 和受限射界交换 |
| 轻量型 | 后坐 `×1.25`，CPU/PG 附加负载更低 | 后坐升到 1.25× | 升到 1.25× | 升到 1.25×，最不适合轻量底座 | 低预算配装选择，和重稳型形成取舍 |

可以进一步设计成“长程 + 高膛压但后坐更大”“重稳但初速 / 射程受限”“轻量低成本但散布略差”等双向取舍。**验收平衡时应确认没有某个底座对所有材质严格最优**，否则所谓配装选择会退化成唯一答案。建议先出一张“材质 × 管长 × 底座”的数值矩阵，并做真实弹道试射验证。

## 5. 参数修改风险排序

这里的“风险”指改动 CBC 行为、破坏既有玩法或引入性能 / 兼容问题的风险，不是实现工作量。

| 参数 / 通道 | 风险 | 说明与约束 |
|---|---|---|
| `baseSpread`、`spreadReductionPerBarrel` | **最低** | 只影响随机散布，不参与故障、装填、应力、射程解算；本模组火控当前也不依赖散布。保持非负即可，适合第一版先做 |
| `baseRecoil` / 后坐倍率 | **最低，推荐 `onRecoil` 覆盖** | 在底座 BE 覆盖最终后坐，不影响 CBC 全局公式；自动涵盖弹种附加后坐。仅在 Sable 子空间有物理效果；系数需有合理上下限 |
| `projectileLifetime` | **低** | 只改弹丸存活时间和有效射程。调得过大会在 CBC 开启 `projectilesCanChunkload` 时增加强制加载区块范围与存活实体开销；建议首版倍数在 0.8–1.5 内。改后必须同步我方火控的寿命与射程 |
| `baseSpeed`、`speedIncreasePerBarrel`、`maxSpeedIncreases` | **低到中** | 只影响初速及由其决定的弹道 / 提前量；不动安全管长就不会改变炸膛 / 哑火判定。结果必须有限且为正，避免极端初速导致跨区块、命中异常或性能问题；改后必须同步火控提前量 |
| `maxBarrelLength` | **高，第一版不要碰** | 直接决定 CBC 的 squib / 炸膛阈值。改大可能让原本会炸的超长炮变安全，改小会让已有合法炮突然炸；这是失败机制不是性能旋钮 |
| `weight` | **中高，不建议首版碰** | 决定 Create 应力、炮车速度 / 转向等，不是单纯的“开火性能”参数；改动会牵连整个动力网络和既有数值口径 |
| `connectsInSurvival`、`isWeldable`、`weldDamage`、`weldStressPenalty` | **不建议** | 属于装配 / 焊接机制；其中机炮代码并不读取 `weldStressPenalty`，拿它做机炮性能旋钮没有意义 |

**关于“不要直接改材质记录”的补充**：CBC 的 `AutocannonMaterialProperties` 是 record，材质对象在注册表中，所有炮座 / 存档共享；直接改它等于全局改材质。即使将来要做全局平衡调整，也应该是单独的数据包 / 配置决策，不应和“步行机专用底座”混在一起。

## 6. 火控、射程上限与负载同步

参数生效后，必须让“物理上真正打出的值”和“我们火控认为的值”完全一致：

1. **提前量与弹道解算**：[CbcCannonMountStation.java](../src/main/java/com/combatwalkers/armament/compat/createbigcannons/CbcCannonMountStation.java#L475-L527) 与约 757 行重算处应使用生效后的初速、寿命；[CbcCannonHeadClassifier.java](../src/main/java/com/combatwalkers/armament/compat/createbigcannons/CbcCannonHeadClassifier.java) 的 `autocannonLeadSpeed` / `Head` 需要能取得底座参数或统一由站点注入生效值，避免两处公式漂移。
2. **64 格自律上限**：[CbcCannonMountStation.java](../src/main/java/com/combatwalkers/armament/compat/createbigcannons/CbcCannonMountStation.java#L234) 的 `min(64, speed × lifetime)` 让当前所有材质的自律门限都恒为 64。如果底座提高射程，却保留这个硬上限，远程底座的射程提升在自律交战中选择不到，玩法上看不出来。需要同步决定：把上限做成底座档案可配置、或随底座射程放宽；同时最好用真实弹道 profile（阻力、重力）而不是朴素的 `speed × lifetime` 判断有效射程。若暂时不动 64 格上限，应在玩家提示和文档中说明“自律交战距离仍为 64 格”，避免误以为没有生效。
3. **CPU / PowerGrid 负载**：`LoadAdmission.evaluate` 只使用 `station.loadRequirement()`，而当前 `loadRequirement` 来自 `head.load()`。若底座是性能取舍的一部分，需要把底座附加 CPU/PG 负载并入站点需求；被容量拒绝的站点不占资源也不授权开火。UI 的武器 / 站点信息（`CannonMountInfo` 投影）也应能显示底座型号、附加负载和生效后的关键参数，便于玩家做配装判断。
4. **同步与持久化**：底座档案是服务端权威数据，客户端 UI 需要同步必要展示值；存档中只保存底座方块 / BE 类型与原有站点绑定，不把每次开火的临时生效值写回材质或 NBT。

## 7. 步行机专用火炮底座与“完全转移”特化实现

### 7.1 现状

目前步行机特化实现挂在原版 CBC 炮座上：

- [CannonMountBlockEntityMixin.java](../src/main/java/com/combatwalkers/mixin/CannonMountBlockEntityMixin.java#L44-L45)：`@Mixin(CannonMountBlockEntity.class) implements CbcFireControlMount`，实现火控接管、限速瞄准、授权开火、炮口世界位姿、炮膛状态快照、弹壳回收槽、红石拦截，以及装配 / 拆解 / 读盘时刷新 [CbcCannonMountRegistry.java](../src/main/java/com/combatwalkers/armament/compat/createbigcannons/CbcCannonMountRegistry.java)。Mixin 作用在类上，所以普通世界中的 CBC 炮座也携带这套能力。
- [CbcCannonMountStationFactory.java](../src/main/java/com/combatwalkers/armament/compat/createbigcannons/CbcCannonMountStationFactory.java)：筛选 `level.getBlockEntity(pos) instanceof CannonMountBlockEntity`、已装配且炮种可分类的炮座，生成站点。
- [CbcCannonMountCatalog.java](../src/main/java/com/combatwalkers/armament/compat/createbigcannons/CbcCannonMountCatalog.java)：从注册表快照构建 `CannonMountInfo` 投影。
- [CbcOrdnanceSupply.java](../src/main/java/com/combatwalkers/armament/compat/createbigcannons/CbcOrdnanceSupply.java)：供弹路径按 `instanceof CannonMountBlockEntity` 读取炮座与 contraption。
- [MountedAutocannonContraptionMixin.java](../src/main/java/com/combatwalkers/mixin/MountedAutocannonContraptionMixin.java)：按 `entity.getController() instanceof CbcFireControlMount` 判断是否禁止 CBC 原生自动开火 / 接管弹壳回收；这一层按接口识别，不绑定具体方块，可继续复用。

### 7.2 推荐路线 A：继承 CBC 底座 BE，但使用自己的方块与 BE 类型

1. **新方块**继承 CBC `CannonMountBlock`，沿用 Create 动力学属性、红石状态、扳手 / 碰撞形状 / 放置旋转等；重写 `getBlockEntityType()` 返回本模组自己的 `BlockEntityType`。
2. **新 BE**：`WalkerCannonMountBlockEntity extends CannonMountBlockEntity implements CbcFireControlMount`，把 `CannonMountBlockEntityMixin` 里的步行机逻辑搬进子类。CBC 的 `mountedContraption` 是 protected，`isRunning()`、getter、`applyRotation` 等可复用；不再靠 `@Shadow` 访问私有 `running`。
3. **新 BE 类型只包含新方块**，不要加入 CBC 原版 `CANNON_MOUNT` 的 `validBlock`。原因之一是 CBC 的 `SimpleBlockMountProperties.Serializer` 会对 `beType.getValidBlocks()` 逐个查找 JSON 键，新方块缺少顶层键会 NPE 并导致整份配置被跳过，反而破坏原版炮座的俯仰配置。用 CBC 公开的 `CannonMountPropertiesHandler.registerBlockMountSerializer(ourType, new SimpleBlockMountProperties.Serializer())` 注册自己的序列化器，并按 CBC 的 `cannon_mounts/block_entities/...` 目录约定为新 BE 类型提供 `autocannon` / `big_cannon` 的俯仰角 JSON；缺了会退化成 0°/0°，炮根本抬不起来。
4. **能力、渲染与 Flywheel**：CBC 只给自己的 `CANNON_MOUNT` / 延伸器注册物品能力，新 BE 类型需要自行注册或让 BE 提供 capability。渲染方面，复用 CBC 的 `CannonMountBlockEntityRenderer` 需要适配新的 BE 类型；更重要的是，该 BER 在 `VisualizationManager.supportsVisualization(level)` 为真时会直接 `return`，改由 CBC 的 `CannonMountVisual` 绘制转动部件。因此必须为新的 BE 类型注册 Flywheel visual（`CannonMountVisual`），否则开启 Flywheel 的客户端只能看到静态底座、看不到旋转座 / 炮架轴，或出现渲染异常。
5. **薄 Mixin 只保留 CBC 内部私有兼容钩子**：CBC `CannonMountBlockEntity` 有三处 `CBCBlocks.CANNON_MOUNT.has(state)`：构造时读取朝向、`tick` 中空闲复位、`assemble()` 入口。新方块不是 CBC 原版方块，若不处理会被拒绝组装 / 复位或初值错误。另外 `tick` 中把炮座输入转速置零的 `@Redirect` 也需要保留（子类覆盖方法可能绕过原 Mixin）。这些钩子必须按实例类型门控：只对新 BE 生效，普通 CBC 炮座完全按原版走。
6. **注册表与站点只认新底座**：把 `CbcFireControlMount` 的 `implements` 从 `CannonMountBlockEntityMixin` 移除（Mixin 不再给原版 CBC 炮座加 duck 能力）；只在新 BE 的生命周期方法里调用 `CbcCannonMountRegistry.refresh(this)`。站点工厂 / 目录 / 供弹因为新 BE 仍是 `instanceof CannonMountBlockEntity`，大部分代码不用重写；`StationId` 可继续使用 `cbc_mount:<pos>`，位置绑定的配置在替换到同一坐标时能够恢复。

**路线 A 的工作量估计**：约 4–8 个工作日（含把 duck 逻辑从 Mixin 搬进子类、注册、测试和旧存档回归；不含参数档案数值平衡）。难度中高，风险中等。

### 7.3 CBC 对“自己那个方块”的硬编码风险

新方块继承的是方块类，但 CBC 多处是按 `CBCBlocks.CANNON_MOUNT` 方块身份判断，不会识别子类：

| CBC 位置 | 影响 | 处理建议 |
|---|---|---|
| `CannonMountBlockEntity` 构造 / `tick` / `assemble` 三处 `CBCBlocks.CANNON_MOUNT.has(state)` | 不处理会被拒绝组装、初始朝向 / 空闲复位异常 | 必须扩展；通过薄 Mixin 以实例类型门控 |
| `CBCSableConnectivityUtils.isCannonMountAirGap` / `getCannonMountGaps`，以及 CBC 的 Sable mixin（热图 / 连通性处理） | **最高技术风险**：新炮座周围可能不再被标记为正确的“空气间隙”，影响 Sable 子空间的连通 / 热气断点 | 必须扩展到新方块，并用真实 Sable 船体 GameTest 与客户端实机验证 |
| `CannonMountExtensionBlock`、炮座延伸器、液压转向器等 | 只有 CBC 原版方块能接延伸器 / 转向器 | 若要保留此能力，需要逐处扩展；否则明确第一版新底座不支持 |
| `CBCArmInteractionPointTypes`、`SimulatedCompat`、`ContraptionRemix`、`CBCChecks` 等 | 机械臂交互、被其他装置搬动、部分模拟 / 检测行为可能丢失或异常 | 对步行机核心玩法影响较小，先列为低优先级兼容项并在文档中说明边界 |
| 渲染 / 数据包 / 能力 | 漏注册会出现俯仰 0°/0°、看不到转动部件、无物品能力等 | 按 §7.2 第 3、4 条全部补齐 |

### 7.4 路线 B：完全独立 BE（不推荐第一版）

若不继承 CBC `CannonMountBlockEntity`，就需要自己重做装配、偏航 / 俯仰驱动、重装配、拆解、炮座接口、应力与红石行为；同时 CBC 多处 `instanceof CannonMountBlockEntity` 仍按父类判断，独立类反而需要改更多 CBC 代码或接受功能缺失。估计约 1.5–3 周，难度高、风险高。第一版应走路线 A，把“新底座可独立存在”和“完全重写 CBC 炮座机制”分开。

### 7.5 存档、玩法迁移与许可

- **破坏性变更**：更新后，旧存档步行机上已装配的 CBC 原版炮座会从站点列表消失，手动开火回归原版 CBC 行为。这是“完全转移”的预期结果，但玩家需要知道。装配状态必须拆解后，在合适位置改装新底座并重新装配炮；原位置放置新底座可沿用按位置保存的配置。建议提供转换 / 替换说明或升级配方，并在 CHANGELOG 明确标注。
- **资产许可**：CBC `neoforge.mods.toml` 声明 `MIT and CC BY-NC-SA (see github for details)`。代码可参考 MIT 部分，但模型 / 贴图不能想当然按 MIT 复制；公开分发前应核对上游仓库的资产许可说明，保留模型中的 Blockbench credit，并遵循非商业、署名、相同方式共享等要求（具体以 CBC 仓库说明为准）。第一版可先复用资产并在文档中记录来源，后续要发布 / 商用前再确认。

## 8. 底座参数档案：字段与数据流建议

建议为每个底座类型准备独立的数据包 JSON（具体命名和 schema 实现时定），大致包含：

| 分组 | 字段示例 | 说明 |
|---|---|---|
| 机炮弹道 | `baseSpeedMultiplier`、`speedIncreaseMultiplier`、`maxSpeedIncreasesAdd`、`projectileLifetimeMultiplier` | 作用到 CBC 机炮材质属性 |
| 机炮散布 | `baseSpreadMultiplier`、`spreadReductionMultiplier` | 结果不能小于 0 |
| 大炮 | `bigCannonSpeedMultiplier`、`bigCannonSpreadMultiplier` | 只作用于 `shoot` 的速度 / 散布参数 |
| 后坐 | `recoilMultiplier` | 底座 BE 覆盖 `onRecoil` 时使用 |
| 火控 / 负载 | `engagementRangeCap`（可选）、`extraCpu`、`extraPowerGrid` | 与站点解算、`LoadAdmission`、UI 同步 |
| 俯仰射界 | 独立沿用 CBC `cannon_mounts` 的 `pitch_range` | 不建议和参数档案混在同一个文件 |

数据流：

```text
方块 / BE 类型（本模组新底座）
        │ 加载时解析
        ▼
底座参数档案（服务端权威、可同步）
        │ 仅当 controller 是该底座时套用
        ├──► MountedAutocannonContraption#fireShot：局部生效材质属性（速度 / 散布 / 寿命）
        ├──► MountedBigCannonContraption#fireShot：shot 速度 / 散布倍率
        ├──► 底座 BE#onRecoil：最终后坐力倍率
        ├──► CbcCannonMountStation / CbcCannonHeadClassifier：同一套生效初速与寿命
        └──► 站点负载：head.load() + 底座附加 CPU/PG
```

实现上优先选择最小侵入的注入点：能通过 BE 子类覆盖（`onRecoil`）解决的不做 Mixin；必须改 CBC `fireShot` 内部读取的地方才做版本钉死（CBC 5.11.7）的 `@Redirect` / `@ModifyVariable`。任何 Mixin 都必须只在“控制器属于本模组底座”时改变数值，否则直接返回原值，确保普通 CBC 炮座零变化。

## 9. 推荐落地顺序

### 第一期：新底座可用，行为与 CBC 一致

- 新方块 + 自有 `BlockEntityType` + BE 子类，复用 CBC 炮座模型资产（核对许可）；
- 注册 BER 适配、Flywheel `CannonMountVisual`、物品能力、俯仰序列化器与 JSON；
- 把步行机逻辑从 `CannonMountBlockEntityMixin` 搬进新 BE，移除原版炮座上的 duck 接口，让普通 CBC 炮座不再是站点；
- 处理三处方块身份判断、Sable 连通性空气间隙和基础渲染；
- 参数档案先全部是中性的 1.0 / 0，确认新底座真实装配、手动开火、拆解、重进存档与 CBC 原版等价。

### 第二期：底座参数档案与火控同步

- 参数数据包加载 / 同步与档案注册；
- 机炮 `fireShot` 生效属性（先做低风险的散布、后坐，再做寿命、初速）、大炮速度 / 散布倍率；
- 底座 `onRecoil` 覆盖；
- `CbcCannonMountStation` 两处实时计算、`CbcCannonHeadClassifier`、64 格自律上限策略、`LoadRequirement` / `LoadAdmission` 与 UI 投影同步；
- 三种材质 × 多个底座的数值矩阵和 GameTest。

### 第三期：衍生型与玩法扩展

- 基础型、长程型、高膛压型、重稳型、轻量型等衍生底座（方块 + 档案 + 配方 + 提示）；
- 旧存档迁移 / 升级配方说明；
- 如需要再评估大炮射程硬上限、底座专属射界、附属模组材质兼容测试。

## 10. 验证与验收清单

实现时（不是本次文档提交）至少覆盖：

- [ ] 三种材质 × 各底座型号 × 多个合法管长：生效初速、散布、寿命、后坐与公式一致，边界值（零散布、非法超长）行为不变。
- [ ] 真实装配 GameTest：新底座装配机炮 / 大炮，实际生成弹丸的初速、寿命与预期一致；覆盖手动 / 站点授权开火路径。
- [ ] 回归：普通 CBC 炮座在任何位置都不套用底座档案，数值与当前 0.0.50 完全一致。
- [ ] 火控同步：站点解算、提前量、射程门限与 CBC 实际值一致；若改 64 格上限，验证自律交战距离确实反映差异。
- [ ] 负载：底座附加 CPU/PG 进入准入；超预算站点不占资源也不开火。
- [ ] Sable：真实船体上装配新底座、开火后坐与结构连通性正常；普通世界无物理后坐时表现与 CBC 一致。
- [ ] 客户端：BER 与 Flywheel 两种渲染路径都能看到旋转座 / 炮架轴，无缺失模型或闪烁。
- [ ] 存档：旧存档加载、拆解 / 重装、在旧坐标放置新底座后的绑定恢复。
- [ ] 文档：CHANGELOG 标注“原版 CBC 炮座不再作为步行机站点”的破坏性变更，给出迁移方法；记录 CBC 资产许可核对结果。

## 11. 尚未拍板的问题

1. 是否第一版就做“完全转移”（原版 CBC 炮座退出步行机站点），还是先以兼容模式并行一段时间？完全转移是明确目标，但需要迁移提示。
2. 自律 64 格上限是做成底座可配置、统一放宽，还是第一版保持 64 并明确提示？这直接决定远程底座在自律玩法里是否有体感收益。
3. 底座参数档案的字段命名、取整规则、倍率上下限、同步方式；以及是每个方块一套档案还是按底座类型继承。
4. 大炮是否在第一版就套速度 / 散布倍率，还是等机炮档案稳定后再做（大炮没有 lifetime 字段，需要单独设计射程表达）。
5. 各衍生型的具体数值与配方、是否牺牲俯仰射界 / CPU/PG、如何避免某个底座成为全材质唯一最优。
6. 模型贴图是临时复用 CBC 资产并保留署名，还是制作本模组自有美术资产。

---

**一句话总结**：技术上可行且路径清晰：先做“可独立承载步行机特化实现的新底座”（路线 A），再把底座做成数据驱动的参数档案，通过局部生效的材质属性、`onRecoil` 覆盖和 `fireShot` 参数注入改变真实弹道与后坐，并同步我们的火控、负载和自律射程；第一版只动散布、后坐、寿命、初速等性能参数，不碰炸膛、重量和焊接机制。
