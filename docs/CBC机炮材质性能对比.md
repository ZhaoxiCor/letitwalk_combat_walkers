# Create Big Cannons 机炮材质性能对比（CBC 5.11.7 / MC 1.21.1）

> 研究分支：`research/cbc-autocannon-materials`（基于 `origin/main` 9e90ad9）
> 分析对象：实际加载的 `[机械动力：火炮] createbigcannons-5.11.7+mc.1.21.1.jar`
> SHA-256 `EA017AB94637032D039899D88404838D173FA0E6286657CAE6A6C3AF459E87CA`（与仓库 `libs/createbigcannons-5.11.7+mc.1.21.1.jar` 一致，modId `createbigcannons`，version `5.11.7`）
> 方法：CFR 反编译 jar → 读 `MountedAutocannonContraption.fireShot` 等源码；MC 1.21.1 的 `Projectile.getMovementToShoot` 用官方 mojmap 映射 + `javap` 字节码核对；数值与 jar 内数据文件、本机 `config/createbigcannons-server.toml` 交叉核对。首轮仅研究；随后按结论在 **0.0.49 / 0.0.50** 中把本模组机炮初速与 CPU/PG 负载口径与 CBC 对齐（见 §7）。

## 1. 一句话结论

CBC 的机炮（autocannon）只有三种已注册材质：**铸铁 `cast_iron`、青铜 `bronze`、钢 `steel`**。材质只决定**初速/加速曲线、散布、炮管安全长度、弹丸寿命（射程）、后坐力、重量、焊接成本**；单发伤害、穿深和射速由**弹种**和炮闩红石档位决定，与材质无关。三者差异概括：

- **铸铁**：短管爆发最高——只要炮闩后 2 节就吃满 9.0 格/刻（180 m/s）、散布归零；最轻的后坐（1.0）、次轻重量（1.5/格）、焊接只耗 1 耐久；但弹丸只活 11 刻（0.55 s，无阻挡理论约 94 格），安全长度仅 3 节。
- **青铜**：最轻（1.0/格）→ 底座应力最省、炮车机动/转火最好；满性能需 3 节：7.5 格/刻（150 m/s）、零散布；寿命 25 刻（1.25 s，理论约 166 格）；后坐居中（2.0）；焊接耗 1；安全长度 5 节，冗余大。
- **钢**：最重（2.5/格）、后坐最大（3.0）、焊接一次耗 2 耐久；满性能需 4 节：9.0 格/刻（180 m/s）、零散布；寿命 60 刻（3 s，理论约 406 格）——射程王；安全长度 7 节，但超过 4 节的部分只增重、无任何性能收益。

> 关键细节：CBC 里 **炮闩后的每一节 `IAutocannonBlockEntity`（炮管 `AutocannonBarrelBlock` 和复进簧 `AutocannonRecoilSpringBlock`）都计入“炮管节数”**（既用于加速/减散布，也用于超长判定），炮闩本身不计。下文用 **k = 炮闩之后连续可用的节数（含复进簧）**。装配要求 `cannonLength ≥ 2`，所以合法机炮至少 k=1；表中 k=0 只是理论基准。

## 2. 三种材质的原始属性（默认值）

默认值硬编码在 `rbasamoyai.createbigcannons.index.CBCAutocannonMaterials`，与 jar 内示例 JSON 的数值一致。

| 属性（JSON 字段） | 铸铁 cast_iron | 青铜 bronze | 钢 steel |
|---|---:|---:|---:|
| `maximum_barrel_length` | 3 | 5 | 7 |
| `weight` | 1.5 | 1.0 | 2.5 |
| `base_spread` | 2.0 | 2.5 | 3.0 |
| `spread_reduction_per_barrel` | 1.5 | 2.0 | 1.5 |
| `base_speed`（格/刻） | 5.0 | 3.0 | 3.0 |
| `speed_increase_per_barrel` | 2.0 | 1.5 | 1.5 |
| `max_speed_increases` | 2 | 3 | 4 |
| `projectile_lifetime`（刻） | 11 | 25 | 60 |
| `base_recoil` | 1.0 | 2.0 | 3.0 |
| `connects_in_survival` | false | false | false |
| `is_weldable` | true | true | true |
| `weld_damage`（每次焊接耗焊具耐久） | 1 | 1 | 2 |
| `weld_stress_penalty` | 1 | 0 | 2 |

工具提示里的 “Maximum Length：N blocks (including breech)” 显示的是 `maximum_barrel_length + 1`，即**含炮闩**的总格数：铸铁 4 格、青铜 6 格、钢 8 格；换算成炮闩后的安全节数 k 就是 3 / 5 / 7。

## 3. 代码里这些数值实际怎么生效

核心：`MountedAutocannonContraption.fireShot(ServerLevel, PitchOrientedContraptionEntity)`。从炮闩（`startPos`）沿炮口方向走，每遇到一个 `IAutocannonBlockEntity` 且其 `ItemCannonBehavior` 为空（`canLoadItem`）就 `barrelTravelled++`；炮管、复进簧、把手炮闩都是 `AutocannonBlockEntity` 子类，因此都算。循环结束后再补一次炮口外格并生成弹丸。

```
k            = 炮闩后连续可用的节数（炮管 + 复进簧；炮闩不计）
speed(k)     = base_speed + speed_increase_per_barrel × min(k, max_speed_increases)     [格/刻；×20 = m/s]
spread(k)    = max(0, base_spread − spread_reduction_per_barrel × k)
lifetime     = projectile_lifetime                                                        [刻，固定不随 k 变]
```

- **初速与加速**：`projectile.shoot(dir, speed, spread)`，`speed` 就是弹丸初速度（格/刻）。加速只在 `k ≤ max_speed_increases` 时逐节加上去，超过后不再增加。9.0 格/刻 = 180 m/s，7.5 = 150 m/s，6.0 = 120 m/s。`setChargePower(barrelTravelled)` 对机炮是空实现（`AbstractAutocannonProjectile` 没有覆写），所以 k 不会通过“装药”影响伤害。
- **散布**：`spread` 传给原版 `Projectile.shoot(..., velocity, inaccuracy)`。MC 1.21.1 的 `getMovementToShoot` 是 `normalize(dir) + 三个轴各加 triangle(0, 0.0172275 × inaccuracy)` 后再乘速度。即 spread 不是角度，而是一个“不准确度”参数：**每轴最大偏转约 ±0.987° × spread**（三角分布，集中在 0 附近）；两轴合成 RMS 约 0.57° × spread。**spread 降到 0 = 完全没有随机偏差，弹道笔直。**
- **寿命/射程**：`AbstractAutocannonProjectile.tick` 每刻 `--ageRemaining`，归零即 `discard()`。`projectile_lifetime` 是唯一的硬射程上限（对所有弹种一样）。考虑弹丸阻力 `drag = 0.01`（每刻速度 ×0.99）和重力 `−0.025 格/刻²`，从满速、水平发射、无阻挡时：
  `射程上限 ≈ 0.995 × v0 × (1 − 0.99^N) / 0.01` 格，下坠约 1.5 / 7.2 / 37.4 格（铸铁 / 青铜 / 钢）。
- **超长炮管（卡弹/炸膛）**：`maximum_barrel_length` 不限制放置或装配，只在开火时检查：当 `k > maximum_barrel_length` 且 `canFail`（`failure.disableAllCannonFailure=false`，**本机配置为 false**）且该弹 `can_squib=true`（CBC 的 AP/Flak/机枪弹都是）→ **哑火**：弹丸被塞进超长那一节的 `ItemCannonBehavior`，不生成弹丸、不后坐，`breech.handleFiring()` 仍会进入冷却并播放音效。**下一次**开火走到那一节时因已被占用 → 移除该弹并触发失败逻辑：在卡弹点产生威力 2.0 的爆炸并删除该处向前 10 格炮管方块、叫控制器解体（`controller.disassemble()`）。若 `disableAllCannonFailure=true`，超长不失败：速度仍受 `max_speed_increases` 封顶，散布继续逐节减到 0。
- **重量（`weight`）**：`getWeightForStress() = 整炮方块数 × weight = (1 + k) × weight`（整炮方块数 = 炮闩 + k 节；有复进簧也计入）。用途有三：
  1. **炮座应力**：`CannonMountBlockEntity.addToGoggleTooltip` 显示 `俯仰/偏航接口应力 = 总重`；当前转速下总应力 = `总重 × (|俯仰转速| + |偏航转速|)`（每个转轴接口的应力影响都是总重，Create 应力 SU）。
  2. **炮车机动**（`CannonCarriageEntity.getWeightModifier`，仅当 `cannonWeightAffectsCarriageSpeed=true`，本机为 true）：`倍率 = 3.0 × 5 / 总重 = 15 / 总重`（3.0 是大炮铸铁材质的 weight，作为基准）；`carriageSpeed = 0.04 × 倍率` 格/刻、`carriageTurnRate = 1.0 × 倍率` °/刻（本机配置值即默认值）。
  3. **玩家直接乘坐操纵时的转火系数**（`PitchOrientedContraptionEntity.getRotationCoefficient`，被客户端 `Entity.turn` mixin 使用）：`max(1 / 总重, 0.1)`；固定炮座不走这条；由炮座/火控驱动时也不走这条。

  > 注意：物品 Shift 提示里 “Weight Impact” 的值写成 `_%sx RPM_`，但 5.11.7 代码中重量实际进入的是上面三条（应力 SU、炮车速度/转向倍率、乘坐转火系数），**并不会乘射速**；射速只由炮闩红石档位决定。
- **后坐力**：`recoil = (base_recoil + 弹种.added_recoil) × autocannonRecoilScale(0.5)`，方向沿 -炮口方向，作为 `controller.onRecoil` 传给底座。CBC 5.11.7 里 `ControlPitchContraption.onRecoil` 默认只在安装了 Sable 时调用 `SableCompat.recoilCannon`：再 `× sableRecoilMultiplier(40.0)` 并对**包含炮座中心点的 Sable 物理 SubLevel** 施加力（1 步）。不在 Sable 物理体上 = 物理后坐为 0（只有动画/音效）。本机装有 Sable，且其配置为 40.0。
- **焊接**：三者 `is_weldable=true`、`connects_in_survival=false`——生存模式放置不会自动连接，必须用炮具（Cannon Welder，耐久 64）焊接；每次成功焊接扣 `weld_damage` 点焊具耐久（铸铁/青铜 1 → 64 次；钢 2 → 32 次）。`weld_stress_penalty` 在 5.11.7 里**只被大炮 `MountedBigCannonContraption.getMaxSafeCharges` 读取**，机炮代码完全不读，机炮的 1/0/2 是未被使用的数据。
- **与材质无关的部分**：单发实体伤害写在弹种数据里（AP 14、Flak 10、机枪弹 8），`AbstractCannonProjectile` 里 `damage = entityDamage()`，不随初速变化；但**方块穿透/破坏**用 `momentum = 质量 × 速度 × 入射角 × 速度加成`（`velocity > 1.0 格/刻` 起每格 +10% 加成），所以材质带来的初速会显著影响穿甲/破块与击退方向向量，不影响对实体面板伤害数值。射速由炮闩 `FIRE_RATES` 随红石档位决定（10–300 RPM），材质也不影响射速。

## 4. 逐节性能表（k = 炮闩后节数，含复进簧）

“总重”= `(1+k) × weight`，也就是 CBC 每转轴接口的应力影响数值。“初速”为格/刻（括号内 m/s）。粗体行是满性能最优配置。

### 铸铁 cast_iron（weight 1.5）

| k | 总重 | 初速 | spread | 说明 |
|---:|---:|---:|---:|---|
| 0 | 1.5 | 5.0 (100) | 2.0 | 理论基准（只有炮闩，无法装配） |
| 1 | 3.0 | 7.0 (140) | 0.5 | |
| **2** | **4.5** | **9.0 (180)** | **0.0** | **★ 满性能（总共 3 格；例：复进簧+1 炮管，或 2 炮管）** |
| 3 | 6.0 | 9.0 (180) | 0.0 | 安全上限，无额外收益 |
| 4 | 7.5 | — | — | 超出上限：默认配置下哑火/卡弹 |

### 青铜 bronze（weight 1.0）

| k | 总重 | 初速 | spread | 说明 |
|---:|---:|---:|---:|---|
| 0 | 1.0 | 3.0 (60) | 2.5 | 理论基准（只有炮闩，无法装配） |
| 1 | 2.0 | 4.5 (90) | 0.5 | |
| 2 | 3.0 | 6.0 (120) | 0.0 | 散布已归零 |
| **3** | **4.0** | **7.5 (150)** | **0.0** | **★ 满性能（总共 4 格；例：复进簧+2 炮管）** |
| 4 | 5.0 | 7.5 (150) | 0.0 | 无收益，只增重 |
| 5 | 6.0 | 7.5 (150) | 0.0 | 安全上限，无收益 |
| 6 | 7.0 | — | — | 超出上限：哑火 |

### 钢 steel（weight 2.5）

| k | 总重 | 初速 | spread | 说明 |
|---:|---:|---:|---:|---|
| 0 | 2.5 | 3.0 (60) | 3.0 | 理论基准（只有炮闩，无法装配） |
| 1 | 5.0 | 4.5 (90) | 1.5 | |
| 2 | 7.5 | 6.0 (120) | 0.0 | 散布已归零 |
| 3 | 10.0 | 7.5 (150) | 0.0 | |
| **4** | **12.5** | **9.0 (180)** | **0.0** | **★ 满性能（总共 5 格；例：复进簧+3 炮管）** |
| 5 | 15.0 | 9.0 (180) | 0.0 | 无收益，只增重 |
| 6 | 17.5 | 9.0 (180) | 0.0 | 无收益，只增重 |
| 7 | 20.0 | 9.0 (180) | 0.0 | 安全上限，无收益 |
| 8 | 22.5 | — | — | 超出上限：哑火 |

> 三种材质的 **“安全上限”都高于“满性能所需节数”**：铸铁 3 vs 2，青铜 5 vs 3，钢 7 vs 4。堆到上限（或工具提示的最大长度）除了多耗材料、加重、增加卡弹风险外，**没有任何弹道收益**；青铜 k=4/5、钢 k=5/6/7 都是“死重”。

## 5. 横向对比（满性能配置）

| 维度 | 铸铁 | 青铜 | 钢 |
|---|---|---|---|
| 定位 | 极短管近战、轻量 | 最轻、机动通用 | 远程重装 |
| 满性能 k / 总格数（含炮闩） | 2 / 3 格 | 3 / 4 格 | 4 / 5 格 |
| 满性能示例（炮闩后） | 复进簧+1 炮管（或 2 炮管） | 复进簧+2 炮管 | 复进簧+3 炮管 |
| 最高初速 | 9.0 格/刻 (180 m/s) | 7.5 格/刻 (150 m/s) | 9.0 格/刻 (180 m/s) |
| 散布归零所需 k | 2 | 2 | 2 |
| 满性能时的最大散布容差 | 已为 0 | 已为 0 | 已为 0 |
| 单节基础散布（k=0 的每轴最大偏转） | 2.0（±1.97°） | 2.5（±2.47°） | 3.0（±2.96°） |
| 弹丸寿命 | 11 刻 (0.55 s) | 25 刻 (1.25 s) | 60 刻 (3.0 s) |
| 满速无阻挡理论射程 / 该时间下坠 | ≈94 格 / 1.5 格 | ≈166 格 / 7.2 格 | ≈406 格 / 37.4 格 |
| 安全上限 k（工具提示含炮闩格数） | 3（4 格） | 5（6 格） | 7（8 格） |
| 满性能总重（应力影响） | 4.5 | 4.0 | 12.5 |
| 满性能炮车速度/转向倍率 `15/总重` | 3.33× (0.133 格/刻，3.33°/刻) | 3.75× (0.15 格/刻，3.75°/刻) | 1.2× (0.048 格/刻，1.2°/刻) |
| 玩家直接操纵转火系数 `max(1/总重, 0.1)` | 0.222 | 0.25 | 0.10（被下限钳制） |
| 后坐 `base_recoil` | 1.0 | 2.0 | 3.0 |
| 焊接每次耗焊具耐久（64 耐久 → 次数） | 1（64 次） | 1（64 次） | 2（32 次） |
| `weld_stress_penalty` | 1（机炮不读取） | 0（机炮不读取） | 2（机炮不读取） |

### 5.1 弹种如何叠加后坐

`round.added_recoil`：AP 弹 1.0、高爆（Flak）弹 1.0、机枪弹 0.5。CBC 后坐公式 `(base_recoil + added_recoil) × 0.5`，在 Sable 上再 `× 40`：

| 材质 | AP / Flak（公式值 → Sable 力） | 机枪弹（公式值 → Sable 力） |
|---|---|---|
| 铸铁 | (1.0+1.0)×0.5 = 1.0 → 40 | (1.0+0.5)×0.5 = 0.75 → 30 |
| 青铜 | (2.0+1.0)×0.5 = 1.5 → 60 | (2.0+0.5)×0.5 = 1.25 → 50 |
| 钢 | (3.0+1.0)×0.5 = 2.0 → 80 | (3.0+0.5)×0.5 = 1.75 → 70 |

（单位是 CBC 传给 Sable `applyAndRecordPointForce` 的力数值；仅当炮座中心点位于 Sable 物理 SubLevel 上才有物理效果。非 Sable 结构上三者的物理后坐都为 0。）

## 6. 选型建议

- **要最短、最轻的火力 → 铸铁**：k=2 就满速零散布；总重 4.5、后坐最小、焊具最省。代价是 0.55 s 的弹丸寿命——只适合近距离/自卫；理论 94 格是“无阻挡、满速、刚好 11 刻”的上限，实际打地面目标更短。不要再加第 3 节（除非要预留防卡弹冗余，但超过就是哑火）。
- **要机动、要通用 → 青铜**：weight 1.0 最轻——同样 3 格炮的应力只有铸铁的 2/3，炮车速度/转向倍率最高（3.75×），焊接也只要 1 耐久；满性能 k=3 给 7.5 格/刻 (150 m/s) + 零散布，寿命 25 刻覆盖 166 格级别，后坐居中。冗余 5 节，可放心按“复进簧+2 炮管”造，别超 k=3。
- **要远程/固定重火力 → 钢**：唯一有 60 刻（3 s）寿命和 9.0 格/刻的材质；但总重 12.5 是青铜满性能的 3 倍多、炮车倍率只剩 1.2×、后坐最大、焊具消耗翻倍。适合固定炮座/重装底盘，且 **k=4 即可，5–7 节纯属死重**；60 刻飞行的 37 格下坠意味着打远目标要抬射或打空中目标才能吃满寿命。
- **对 CombatWalkers 的启示（若要按材质做火控/负载模型）**：
  - 初速只取决于 k 与材质，**不要用“炮管方块数”漏算复进簧**（见 §7）。
  - 射程门限用“寿命 × 初速”会高估（实际有 0.01/刻阻力与下坠）。
  - 反后坐/稳定性/负载需求若要接材质，直接用 `weight`、`base_recoil`、`projectile_lifetime`、`base_spread` 这几个现成只读接口即可（`AutocannonMaterial.properties()` 在客户端/服务端都已同步）。

## 7. 与 CombatWalkers 现有代码的差异点与 0.0.49 / 0.0.50 对齐结果

核对 `main`（9e90ad9）后发现两处口径差；第一处已在 0.0.49（初速）与 0.0.50（CPU/PG 负载）修复，第二处仅记录：

1. **（已修复：初速 0.0.49，CPU/PG 负载 0.0.50）`CbcCannonHeadClassifier.countEffectiveBarrelLength` 只数 `AutocannonBarrelBlock`，没有把复进簧算进去**；而 CBC 的 `barrelTravelled` 会把炮闩后的复进簧也当一节（它同样是 `IAutocannonBlockEntity`，`ItemCannonBehavior` 为空）。结果：对“复进簧 + 2 炮管 + 炮闩”的测试炮（见 `docs/火控与武装体系架构共识.md` 中“炮口→两段炮管→复进簧→炮闩”的铸铁机炮），CBC 实际 k=3，旧口径按 2 节算初速：
   - 铸铁：`5 + 2×2`（maxSpeedIncreases=2 封顶）两种算法都是 9.0 → 巧合一致；
   - 青铜：CBC 实际 `3 + 1.5×3 = 7.5`，现算法 `3 + 1.5×2 = 6.0` → **少 1.5 格/刻**；
   - 钢：CBC 实际 `3 + 1.5×3 = 7.5`，现算法 6.0 → **少 1.5 格/刻**。
   **修复**：新增 `CbcCannonHeadClassifier.countAutocannonBarrelTravelled` 与 `Head.autocannonBarrelTravelled`，完全按 CBC `fireShot` 的行走口径（`startPos.relative(initialOrientation)` 起、`presentBlockEntities` 中可装弹的 `IAutocannonBlockEntity` 逐节计数，炮闩不计、占用节停止）；`Head.autocannonLeadSpeed` 以及 `CbcCannonMountStation` 两处实时初速重算改用该节数。`barrelLength`/`barrelCount` 与 `displayLength()` 仍是实际炮管方块数/显示总长，**不变**。**0.0.50** 起 `autocannonLoad` 的 CPU/PG 负载也按该节数计（`autocannonLoad(barrelTravelled)`；系数不变：CPU `1.0 + 0.1×节`、PG `1.0 + 0.2×节`；大炮负载不变）。真实装配 GameTest：青铜+复进簧+2 炮管 → 节数 3、初速 7.5、显示长度 4、负载 1.3/1.6；青铜+2 炮管无复进簧 → 节数 2、初速 6.0、显示长度 3、负载 1.2/1.4；铸铁真实用例节数 3、初速 9.0、负载 1.3/1.6。
2. **`CbcCannonMountStation.autonomousEngagementRange(speed, lifetime) = min(64, speed × lifetime)`**：`MAX_AUTONOMOUS_ENGAGEMENT_RANGE = 64`。三种材质任意合法配置的 `speed×lifetime` 都超过 64（最小是铸铁 k=1 的 7.0×11=77；青铜 k=1 为 112.5，钢 k=1 为 270），**所以目前这个门限恒为 64，材质之间没有区分**。若以后放宽 64 上限，需注意 `speed×lifetime` 忽略阻力与重力会偏乐观：满性能配置的实际上限为 93.7 / 165.8 / 405.5 格（铸铁/青铜/钢），而 `speed×lifetime` 为 99 / 187.5 / 540，且 60 刻的钢弹还会下坠约 37 格。真正飞行解算在 `BallisticSolver` 中用了弹种 profile 的阻力/重力。仅作记录。

## 8. 数据来源与覆盖说明

- 默认属性硬编码在 `CBCAutocannonMaterials`；jar 里的 `data/example_createbigcannons/autocannon_materials/*.json` 属于 **`example_createbigcannons`** 命名空间，数据包加载器 `AutocannonMaterialPropertiesHandler.ReloadListener` 用 `AutocannonMaterial.fromName(id)` 查已注册材质，查不到会抛异常被吞掉 → **这些 JSON 只是示例，不参与实际属性**。要覆盖，需要在数据包中放 `data/createbigcannons/autocannon_materials/<cast_iron|bronze|steel>.json`（默认值即上表硬编码值，二者一致）。`example.json` 未注册，永远不会生效。
- 已扫描本机 mods 目录全部 289 个 jar：除 CBC 自身的示例文件外没有任何 `autocannon_materials/*.json`；三个存档的 `datapacks` 目录为空；未发现其他模组覆盖机炮材质属性。
- 本机 `config/createbigcannons-server.toml` 现值（与默认一致）：`disableAllCannonFailure=false`、`autocannonRecoilScale=0.5`、`cannonWeightAffectsCarriageSpeed=true`、`carriageSpeed≈0.04`、`carriageTurnRate=1.0`、`sableRecoilMultiplier=40.0`。
- 弹种数据（`data/createbigcannons/munition_properties/projectiles/`）：AP `entity_damage=14, durability_mass=2.0, added_recoil=1, can_squib=true, penetration=2, toughness=1`；Flak `entity_damage=10, durability_mass=1.0, added_recoil=1, can_squib=true, penetration=1, toughness=0.5`；机枪弹 `entity_damage=8, durability_mass=0.5, added_recoil=0.5, can_squib=true, penetration=1, toughness=1`；三者 `gravity=-0.025, drag=0.01, deflection=0.70`。

## 9. 关键源码位置（CBC 5.11.7 反编译）

| 主题 | 类 / 方法 |
|---|---|
| 默认材质属性 | `rbasamoyai.createbigcannons.index.CBCAutocannonMaterials` |
| 属性记录与 JSON 解析 | `cannons.autocannon.material.AutocannonMaterialProperties` |
| 数据包加载/同步 | `cannons.autocannon.material.AutocannonMaterialPropertiesHandler` |
| 开火公式、卡弹、后坐、重量 | `cannon_control.contraption.MountedAutocannonContraption#fireShot / #getWeightForStress` |
| 弹丸飞行/寿命/穿甲动量 | `munitions.AbstractCannonProjectile`、`munitions.autocannon.AbstractAutocannonProjectile` |
| 炮座应力 | `cannon_control.cannon_mount.CannonMountBlockEntity#addToGoggleTooltip / #calculateCannonStressApplied`、`CannonMountInterfaceBlockEntity` |
| 炮车重量倍率 | `cannon_control.carriage.CannonCarriageEntity#getWeightModifier / #controlCarriage` |
| 乘坐转火系数 | `cannon_control.contraption.PitchOrientedContraptionEntity#getRotationCoefficient`、`mixin.client.EntityClientMixin` |
| 后坐落到 Sable | `cannon_control.ControlPitchContraption#onRecoil`、`compat.sable.SableCompat#recoilCannon` |
| 焊接耗耐久 | `network.ServerboundUseWelderPacket`、`cannons.autocannon.AutocannonBlock#isWeldable / #weldDamage`、`index.CBCItems#CANNON_WELDER`（durability 64） |
| `weld_stress_penalty` 实际仅大炮使用 | `cannon_control.contraption.MountedBigCannonContraption#getMaxSafeCharges` |
| 射速表 | `cannons.autocannon.breech.AbstractAutocannonBreechBlockEntity#FIRE_RATES` |
| 原版散布实现（已用 javap 核对） | MC 1.21.1 `Projectile#getMovementToShoot(DDDFF)` → `new Vec3(..).normalize().add(triangle(0, 0.0172275×inaccuracy)×3).scale(velocity)` |
