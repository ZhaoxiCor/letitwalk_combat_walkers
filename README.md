# Let It Walk! Combat Walkers

为 Let It Walk! 添加可驾驶战斗步行机、控制椅、武装站点、武器代理、训练武器与 CBC 火控适配的 NeoForge 模组。

## 当前基线

- Minecraft：`1.21.1`
- NeoForge：`21.1.248`
- Java：`21`
- 模组版本：`0.0.56`（候选版；新增红石触发的自适应护盾增强器/反应式装甲增强器与持续生效的自调谐护盾遮罩/电压式纳米薄膜）
- 当前验证：NeoForge `21.1.248` 下构建通过；依赖校验 `25/25`；JUnit `32/32`；清空测试世界后的完整 GameTest `154/154`（21.62s）
- 构建产物：`build/libs/letitwalk_combat_walkers-0.0.56.jar`
- SHA-256：`5D9F122BAAB3B726F862DFB31589948D96D6E82EC1E5B42857651E8FEBF67942`

当前状态以本文件、`CHANGELOG.md` 和最近的 CI/本地发布门禁记录为准。`docs/` 中的阶段记录保留历史上下文，其中旧版本号和旧测试数字不代表当前基线。

规划状态截至 `0.0.47` 已与代码对账：[架构共识第 18 节](<C:/Mod develop environment/CombatWalkers/docs/火控与武装体系架构共识.md#L754>)区分已完成项、仅部分完成项与仍属人工验收／后续功能的边界；`0.0.51`–`0.0.52` 的雷达基础版与扫描档位落地记录见[架构共识第 19 节](<C:/Mod develop environment/CombatWalkers/docs/火控与武装体系架构共识.md>)，`0.0.53`–`0.0.54` 的 HUD 角标、控制器方块与缺装门禁见第 20 节。P2 性能与回执工作不等于整个 P2 路线已全部完成。

## 本轮优化

- **四种减伤增幅方块装备（0.0.56）**：新增红石触发的 `combat_walker_adaptive_shield_amplifier`（自适应护盾增强器，CPU 2 / PG 1，开启耗 2 电量，护盾受伤 -25%，持续 5 秒）、`combat_walker_reactive_armor_amplifier`（反应式装甲增强器，CPU 1 / PG 1，开启耗 2 电量，装甲受伤 -25%，持续 5 秒），以及持续生效的 `combat_walker_self_tuning_shield_mask`（自调谐护盾遮罩，CPU 2 / PG 1，护盾受伤 -10%）、`combat_walker_voltage_nanofilm`（电压式纳米薄膜，CPU 1 / PG 1，装甲受伤 -10%）。四件均为独立的 `WalkerEquipmentSlot`，只能安装在已转换的战斗步行机结构上，每台每种最多一个；带独立 16×16 像素贴图、方块/物品模型、方块状态、掉落表、镐标签、创造标签、合成配方、中英文名称与悬浮提示。
- **红石周期与减伤规则（0.0.56）**：红石增幅器通电且空闲时立即支付 2 电量并开启 100 tick（5 秒）减伤窗口；窗口期间断电不会提前结束或重置，重新通电/高频通断也不会提前再次扣电触发。窗口结束时若仍通电且电量足够则再次支付 2 电量开启下一轮，否则回到待机，重新通电后再开启。电量不足时不扣电、不获得增益，通电期间下一 tick 重试。被动遮罩/薄膜只要方块仍有效安装在当前步行机上即常驻生效，无需红石/电量/冷却。护盾先按护盾减伤倍率承伤，溢出部分再按装甲减伤倍率承伤；同一类减伤多件相乘（红石型 -25% 与常驻型 -10% 同时生效为 `0.75 × 0.90 = 0.675`，即 -32.5%），不同装备的减伤不线性相加。
- **负载、持久化与接入（0.0.56）**：`WalkerEquipmentRules.Snapshot` 现覆盖全部十二个装备槽位；仅四种增幅器原始负载合计 6 CPU / 4 PG，仍由协调器先于武器站预约。红石增幅器的 100 tick 增益计时沿用 `WalkerEquipmentState` 的按槽位冷却存储与核心 NBT 持久化；拆除/替换方块清除对应计时并立即失去减伤。`WalkerCoreBlockEntityMixin.damageCombatWalker` 在受击时通过 `WalkerDamageReduction` 解析当前物理安装与生效窗口，并调用 `CombatWalkerState.hurt(amount, shieldMultiplier, armorMultiplier)`；既有单参数 `hurt(amount)` 行为不变。
- **验证（0.0.56）**：新增 `WalkerDamageAmplifierTest` 8 项 JUnit（四件数值表、红石护盾/装甲增幅器 100 tick 周期与断电续行、窗口结束续费/待机、电量不足原子失败、被动常驻、乘算叠加、分池承伤与溢出裁剪、NBT 持久化与拆除清除），JUnit 总计 `32/32`。新增 `WalkerAmplifierGameTests` 3 项 GameTest（四件方块绑定/重复不叠负载/非步行机拒绝/6 CPU+4 PG/核心 NBT 往返/逐件释放；真实红石驱动护盾增幅器并验证断电保护继续、窗口末 tick 仍生效、通电续费、断电窗口结束后失效；真实 `damageCombatWalker` 验证红石+常驻乘算 0.675、溢出到装甲、窗口失效后被动 10% 仍生效）。完整 GameTest `154/154`（21.62 s）。
- **未包含（0.0.56）**：未做减伤状态的客户端 HUD 倒计时显示、音效/粒子或无线红石频道直连；被动与红石增幅器均未设置额外环境伤害（摔落、着火、溺水等）减免，环境伤害原本即被免疫；贴图与游戏内观感仍需实机确认。

- **六种红石回充/维修方块装备（0.0.55）**：新增 `combat_walker_small_shield_recharger`、`combat_walker_medium_shield_recharger`、`combat_walker_large_shield_recharger`、`combat_walker_small_armor_repairer`、`combat_walker_medium_armor_repairer`、`combat_walker_large_armor_repairer`。六件均为独立的步行机装备槽：只能放置在已转换的战斗步行机结构上，每台每种最多一个；带独立像素贴图、方块/物品模型、掉落表、镐标签、创造标签与有序合成配方（薄板在上、红石块分列左右、对应核心材料居中、驾驶控制件在下；核心材料分别为青金石块/钻石块/海洋之心与铜块/铁块/下界合金块）。中英文名称与悬浮提示同步补齐。
- **红石触发与数值（0.0.55）**：小型/中型/大型护盾回充增量器占用 `CPU 5/10/15`、`PG 2/4/6`，每轮消耗 `电量 2/4/7` 回复 `护盾 2/5/10`；小型/中型/大型装甲维修器占用 `CPU 2/4/6`、`PG 5/10/15`，每轮消耗 `电量 2/4/7` 回复 `装甲 2/5/10`。六种冷却均为 `40 tick（2 秒）`。红石信号只决定是否开启新循环：护盾在冷却就绪且通电时立即消耗电量、回复护盾并进入冷却；装甲在空闲且通电时先进入冷却，冷却结束时才消耗电量、回复装甲。冷却每 tick 独立推进，断电或高频重新通电都不会重置或缩短本轮冷却：护盾本轮已结算，冷却归零后若仍断电则保持待机，重新通电才开启下一轮；装甲已进入冷却的这一轮即使断电也会在冷却结束时照常完成维修，随后仅在有电时开启下一轮。**目标已满时仍支付整轮电量并进入/完成冷却循环，溢出回复量裁剪到机体上限**；电量不足时不回复、不扣电、不产生部分效果；已损毁步行机不可被维修或复活。始终以 `level.hasNeighborSignal` 读取方块六个相邻面的红石信号，步行机移动后仍按当前方块位置实时判断。
- **负载、持久化与接入（0.0.55）**：`WalkerEquipmentSlot` 统一声明各槽位的 CPU/PG、耗电、回复量与效果；`WalkerEquipmentRules.Snapshot` 扩展为全部八个装备槽位的不可变快照并累加负载，`ArmamentCoordinator` 仍先预约装备负载再准入武器站，因此仅安装回充/维修装备时也会创建空武器状态并持续占位。`WalkerEquipmentState` 以按槽位稳定命名的 NBT 保存方块坐标与剩余冷却，拆除/替换方块只清除对应槽位并释放其负载；步行机核心 tick 在协调器之后执行 `WalkerHealthEquipmentRuntime`，属性变化继续走既有 20 tick 客户端同步。旧 `RadarControllerPos` / `AuxiliaryLockControllerPos` 键保持不变。
- **验证（0.0.55）**：新增 `WalkerHealthEquipmentTest` 9 项 JUnit（六件数值表、护盾立即/装甲延迟的 40 tick 周期、满值仍耗电并进入/继续冷却、电量不足原子失败、溢出裁剪与损毁保护、断电不重置冷却且装甲完成本轮维修、高频通断电不能重置冷却/蓄力、八槽位 NBT 与冷却持久化/清除），JUnit 总计 `24/24`。新增 `WalkerHealthEquipmentGameTests` 3 项 GameTest（六种方块物理绑定/重复不叠负载/非步行机拒绝/42 CPU+42 PG/核心 NBT 往返/逐件拆除释放；真实红石方块驱动小型护盾回充、断电期间冷却继续且重新通电不能提前回充、满护盾仍耗电进入冷却；小型装甲维修器 40 tick 蓄力、断电仍完成本轮维修、断电时不开启下一轮），并在真实 Sable 船体测试追加小型护盾回充方块的 `onPlace/onRemove` 绑定与 5/2 负载释放。完整 GameTest `151/151`（20.73 s）。同时将 `main` 上已有的 `ChairGameTests` 旧断言调整为符合其新驾驶权限门禁：未就座的 `WalkerControlPayload` 必须被拒绝。
- **未包含（0.0.55）**：未做客户端实机画面/音效、GUI 状态图标或通过无线红石频道直接触发装备的专用逻辑；目视方块贴图与游戏内稳定性仍需实机确认。本次语义为“红石开启新循环、冷却独立完成”；未实现红石上升沿单次触发。

- **雷达 HUD 角度/半径角标（0.0.53）**：雷达指示器**左上角**显示当前扫描角度（如 `120°`），**右上角**显示当前扫描半径（中文 `64格`、英文 `64m`）；只画数值，无背景框、无说明文字，颜色直接取雷达外环色 `0xE64BD67A`。随 120°/180°/360° 档位与 64/48/32 格半径切换即时变化，雷达未生效或未装备雷达控制器时不绘制。
- **控制器改为安装方块（0.0.54）**：新增功能方块 **雷达控制器**（`combat_walker_radar_controller`）与 **辅助锁定控制器**（`combat_walker_auxiliary_lock_controller`），直接放置在已转换的战斗步行机结构上，不能放在普通地面或普通 Let It Walk! 步行机上；每台步行机每种最多安装一个。两件均为完整方块物品（创造标签 + 合成配方 + 掉落表 + 镐挖掘标签），破坏方块即卸下并释放能力与负载。0.0.53 的控制器“装备”页与物品槽方案已移除：控制器界面恢复三页（属性/配置/核心）与 37 槽布局，旧 0.0.53 物品及其装备 NBT 不再生效。
- **方块绑定与持久化（0.0.54）**：控制器方块在放置/破坏时通过 `CombatWalkerEquipmentBlock` 的服务端 `onPlace/onRemove` 钩子绑定或清除步行机核心上的安装位置；`WalkerEquipmentState` 仅缓存两个方块坐标（核心 NBT `cbwEquipmentState` 的 `RadarControllerPos`/`AuxiliaryLockControllerPos`）。协调器每 tick 以 O(1) 复核缓存位置仍是匹配方块且归属于当前步行机（Sable 船体或紧贴船体表面）；不一致会清除缓存并关闭能力，无需扫描整艘机体。换核心或重新加载世界后，方块位置随核心 NBT 恢复并继续校验。
- **CPU/PG 占用（0.0.54）**：每个已安装控制器方块固定占用 **CPU 5、能量栅格 2**，两件合计 10 CPU / 4 PG，不耗电、不产热。协调器先为控制器方块预约负载，再按剩余预算贪心准入武器站；只安装控制器、尚无武器状态时也会按需创建空武器状态并运行协调器。默认 10 CPU 下两件控制器正好占满 CPU，不能再准入额外机炮；标准核心 20 CPU / 20 PG 可同时承载两件控制器与既有武器。
- **缺装门禁（0.0.54）**：没有实体安装雷达控制器方块时，不执行雷达扫描、不发送雷达 HUD 快照（客户端指示器清除）、自律索敌站点无分配目标且不能开火，控制椅“扫描范围”按键由服务端拒绝并提示需要雷达控制器方块；没有辅助锁定控制器方块时，无法启用辅助瞄准（服务端拒绝并提示），拆除方块会立即清除已启用的辅瞄、锁定框和 HUD 辅瞄状态，重新放置也不会静默恢复旧开关。现有 `AimSource` 仍只有跟随鼠标/自律索敌，尚无“雷达锁定”枚举；所有雷达功能统一受雷达控制器方块门禁约束。
- **未包含（0.0.54）**：不新增“雷达索敌/雷达锁定”瞄准来源、导弹、四联发射器、锁定槽或增幅设备；两个新方块的实机外观、放置手感、HUD 角标清晰度和客户端 B/N 键拒绝提示仍需进游戏确认。

### 控制器方块与雷达 HUD 角标验证（0.0.54）

- 重写 `WalkerEquipmentGameTests` 2 项：方块/方块物品注册与朝向状态、控制器物品不能放在非战斗步行机、重复方块不叠加负载、核心 NBT 往返、旧 0.0.53 物品装备 NBT 被忽略、槽位方块类型不匹配自动清理、拆除方块后能力与负载独立释放；真实组装 Sable 步行机上通过 `onPlace/onRemove` 绑定/清除两个控制器方块，核对无既有武器状态下协调器先预约 5/2→10/4，破坏方块后回落 5/2→0。
- `RadarRuntimeGameTests` 6 项：新增方块控制器的缺装无扫描/HUD/自律分配与 5/2 负载、两控制器先占 10 CPU/4 PG 拒绝 1/1 站点，以及拆除方块后立即释放；原有扇区过滤、实时位置复核、共享航迹隔离与三档切换用例保留。
- 既有 `AssistAimGameTests`、`PilotAuthorityGameTests`、`AutonomousRuntimeReadoutGameTests`、真实装配自律与辅瞄用例改用方块控制器夹具，并核对缺装时辅瞄/雷达请求被拒绝。依赖校验 `25/25`；JUnit `15/15`；清空测试世界后完整 GameTest `147/147`（33.78 s）。

- **扫描范围三档（0.0.52）**：`RadarMode` 提供 `120° / 64 格`、`180° / 48 格`（120° 时的 0.75× 半径）、`360° / 32 格`（0.5× 半径）三档；档位按步行机保存在 `WalkerWeaponState` 的 `RadarMode` 字段，旧存档缺省 120°/64 格。档位切换时旧雷达接触立即清空，下一协调器 tick 以新范围重新扫描；自律开火继续只接受当前雷达观测且在包络内的目标。
- **控制椅“扫描范围”按键**：控制椅键盘界面新增可分配功能“雷达扫描范围切换（120/180/360°）”，默认 **N**（键位配置版本升到 8，旧配置仅在 N 未被占用时自动补绑，可在界面自由改键）。实际就座驾驶员按键后由服务端权威循环 120→180→360→120，写入核心并在动作栏提示角度/半径；非就座者请求被拒绝。
- **雷达指示器放大 1/3**：保持电容条位置与尺寸不变，雷达圆盘直径由 48 像素增至 **64 像素**（48×4/3），仍位于电容条左侧并底部对齐；极窄屏按左侧可用宽度收缩。圆环、扇区线、红点位置与 64/48/32 格半径及 120°/180°/360° 张角联动。
- **未包含（0.0.52）**：仍没有雷达增幅模块、额外耗电/产热、“雷达索敌”瞄准来源、导弹/四联发射器或锁定槽；控制椅按键、动作栏提示与 64 像素雷达排版仍待实机客户端确认。

### 雷达扫描档位验证（0.0.52）

- `RadarCapabilityTest` 4 项 JUnit（总 JUnit `15/15`）：角度/半径边界与投影、`RadarMode` 三档数值与循环/名称回环、360° 半径 32 格边界。
- `RadarRuntimeGameTests` 4 项 GameTest：新增“档位切换与武器状态持久化”——120° 默认快照 64 格；切 180° 立即以 48 格重扫；切 360° 立即以 32 格重扫；NBT 往返保存 360°，空旧存档回落 120°。
- 完整干净世界 GameTest `143/143`（43.30 s），含原有真实装配自律机炮与雷达 HUD 协议用例；`PilotAuthorityGameTests` 追加非就座者不能切换扫描档位。

- **每机共享雷达（0.0.51）**：默认 `64` 格球形范围、前向 `120°` 总张角（左右各 60°）、每 `5 tick` 扫描、最多 `16` 条航迹。扫描原点与水平前向取 Sable 逻辑姿态下的机体中心/外壳朝向；先按既有敌我识别策略过滤，再按距离与方位角筛选。雷达每机只有一个扫描源，不按炮塔重复扫图、不加载区块；探测不检查遮挡，武器开火前仍检查炮口视线。
- **共享航迹源隔离**：雷达直接把观测写入 `SharedTrackTable`，不做表级 `endScan`，因此准星辅瞄锁定但位于雷达扇区外的航迹不会被判丢；雷达开火资格以本轮 `RadarScan` 的观测集合为准，预测航迹不能开火。
- **自律开火雷达门禁**：自律 CBC 机炮只接受雷达本轮观测且当前仍在包络内的目标；分配前和站点 tick 前都复核，普通生物/玩家使用其实时位置，因此两次扫描间转出扇区或超距也会立即停火。手动跟随鼠标准星、手部武器和准星辅瞄不受雷达范围限制。
- **控制椅 HUD 雷达指示器**：绿色圆形雷达紧贴在原有**电容条左侧**（电容条位置与尺寸未动），前向朝上并画出当前扫描扇区；本轮观测目标为实心红点，预测/即将过期为暗红点。客户端用当前机体朝向补偿快照朝向，接触点随转向旋转；独立 `CombatWalkerRadarHudPayload` 只下发范围、张角、快照朝向和最多 16 个归一化接触坐标/类别/观测标记，不含实体 UUID，离座与会话结束清理。
- **未包含**：这次只落地传感器、HUD 和自律开火门禁；“雷达索敌”瞄准来源、导弹/四联发射器、锁定槽、雷达档位/增幅设备仍未实现，后续按探测—锁定—发射—制导分离推进。

### 雷达基础版验证与边界（0.0.51）

- 新增 `RadarCapabilityTest`（3 项 JUnit）：默认参数、球形距离/水平张角边界（含 60° 与 360° 情形）、归一化前/右投影；JUnit 总计 `14/14`。
- 新增 `RadarRuntimeGameTests`（3 项 GameTest）：前向扇区只观测前方目标；自律站点只拿雷达观测目标，且目标在扫描间隔内移到背后时立即失去分配；雷达观测不使无关准星航迹丢失。
- 新增 `RadarHudPayloadGameTests`（2 项 GameTest）：16 条接触上限与编解码往返、inactive 清理、会话代次重发。
- 真实 Sable 步行机 + CBC 机炮自律用例全部通过（步行机朝向改为与西向炮架/目标同一扇区）；完整 GameTest `142/142`。客户端雷达圆环/红点的实际分辨率、GUI 缩放与多人实机观感仍待游戏内确认。

- **可信开火回执**：`FireReceipt` 区分“已确认发射”“已提交但无法确认”“未发射”。训练武器只在自身弹体被世界接受或同步命中链路完成后确认；CBC 5.11.7 的 `void fireShot` 仅作提交，只有其原生路径接受弹丸实体时才确认。普通弹壳或实体不算开火。
- **回执传输与对账**：服务端按站点维护独立代号、单调序号和累计确认数；每个 tick 每位在座驾驶员最多收到一个合并批次。客户端按会话代次去重、忽略旧序号/旧代次，并用服务端累计数校正丢包，不据回执修改弹药、冷却或授权。
- **弹道档案缓存**：核验后的 CBC 弹种档案按“解析后的实际单发弹 + 维度”跨站点共享，不再每个站点每 20 tick 构造临时弹体。数据包重载与服务器停止时失效；未知弹种仍保持未解算。
- **提交门禁与跟踪解算**：自律站点在射速信用未满时复用最多 4 tick 的跟踪解算，不做炮口视线射线；信用窗口打开后每 tick 使用当前弹种与几何新鲜解算并做视线检查。安全、准入、目标资格、对准和原生发射条件不被缓存替代。
- **协调器与展示节流**：没有激活自律站时不再扫描航迹或调用 IFF/分配器；手部适配器保持实例直到驱动或描述变化；站点读数只收集一次。HUD 武装快照在会话内按 5 Hz 重建，新会话代次仍立即完整重发；开火回执走独立事件通道。

### 机炮 CPU/PG 负载按 CBC 节数计（0.0.50）

- **改动**：`CbcCannonHeadClassifier.classifyAutocannon` 改为 `autocannonLoad(barrelTravelled)`——CPU/PG 负载与初速使用同一套 CBC 节数（炮闩后每个可装弹的 `IAutocannonBlockEntity` 节，炮管与复进簧都计 1，炮闩不计；遇到占用节停止）。系数不变：CPU `1.0 + 0.1 × 节`、PG `1.0 + 0.2 × 节`；`autocannonLoad(int)` 函数本身、大炮负载公式与输入、`displayLength()`、`barrelLength`/`barrelCount` 与 `CannonMountInfo` 协议字段均不变。
- **影响**：真实装配“复进簧 + 2 炮管 + 炮闩”的铸铁/青铜机炮由 CPU 1.2 / PG 1.4 变为 **CPU 1.3 / PG 1.6**（3 节），显示长度仍为 4；无复进簧的 2 炮管 + 炮闩仍为 CPU 1.2 / PG 1.4（2 节），显示长度 3。`CbcCannonMountStation` 的站点负载直接取自 `head.load()`，因此站点准入与步行机预留随之按新值执行。
- **验证**：JUnit `11/11`；离线构建通过；清空 `run/world` 后完整 GameTest `137/137`（33.06s）。更新了 `CbcCannonMountGameTests` 的真实机炮 head／站点负载断言（1.3/1.6），青铜+复进簧用例改为 1.3/1.6、无复进簧用例新增 1.2/1.4 断言；`MountedStationRuntimeGameTests` 与 `MountedCannonSableGameTests` 的 `EXPECTED_CPU/EXPECTED_PG` 常量改为 1.3/1.6；`CbcBindingAimGameTests` 合成头按 `barrels + 1` 节计负载。

### CBC 机炮初速口径对齐（0.0.49）

- **问题**：CBC 5.11.7 `MountedAutocannonContraption#fireShot` 把炮闩后每个可装弹的 `IAutocannonBlockEntity` 节（炮管、复进簧等）都计入 `barrelTravelled` 并用于初速/散布；本模组此前只数 `AutocannonBarrelBlock`，装有复进簧的青铜/钢机炮会把炮口初速算少 1 节（如青铜“复进簧+2炮管”按 6.0 而非 7.5）。
- **修正**：新增 `CbcCannonHeadClassifier.countAutocannonBarrelTravelled` 与 `Head.autocannonBarrelTravelled`，按 CBC 的 `startPos`/`initialOrientation`/`presentBlockEntities`/`ItemCannonBehavior.canLoadItem` 逐节行走；`Head.autocannonLeadSpeed` 与 `CbcCannonMountStation` 两处实时初速重算改用该节数。`barrelLength`/`barrelCount` 仍为实际炮管方块数，`displayLength()` 与 `autocannonLoad` CPU/PG 公式不变。
- **验证**：JUnit `11/11`；离线构建通过；清空 `run/world` 后完整 GameTest `137/137`（31.97s）。新增真实装配用例 `autocannonMuzzleSpeedCountsRecoilSpringAsCbcBarrelSection`（青铜+复进簧+2 炮管：节数 3、初速 7.5、显示长度 4、负载 1.2/1.4）与 `autocannonMuzzleSpeedWithoutRecoilSpringCountsOnlyBarrels`（青铜+2 炮管无复进簧：节数 2、初速 6.0、显示长度 3）；既有真实铸铁机炮与大炮用例分别追加节数 3 / 0 断言。

### 战斗步行机目标锁定开关（0.0.47）

- **配置**：`[targeting] lockCombatWalkers = false`，与既有目标开关同在 `config/letitwalk_combat_walkers-common.toml`。它同时控制**准星辅瞄和自律炮塔**是否把其他战斗步行机纳入锁定；关闭时不会把它们送入辅瞄候选/锁定或自律航迹，已经存在的自律航迹与分配也会在下一次复验中被拒绝。不会改动敌对/中立/友好生物、玩家的既有开关，也不改变伤害规则或武器门禁。
- **开启后的规则**：`lockCombatWalkers = true` 时，其他存活且未损毁的战斗步行机可重新作为目标，仍须满足原有范围、视角/视线和武器门禁。自律火控继续应用 `0.0.46` 的同队保护：只有目标实际就座驾驶员与开火机驾驶员同计分板队伍时排除；无驾驶员、无队伍或异队仍可交战。辅瞄不应用这条仅限自律的同队规则。自己、自己的子空间与损毁机体始终排除。
- **实现与生效**：`CombatWalkersConfig.LOCK_COMBAT_WALKERS` 默认 `false`，`EngagementPolicy.fromConfig()` 读取现有 COMMON 值并增加 `allowsCombatWalkers()`。`COMBAT_WALKER` 的基础资格从无条件允许改为读取该开关；`AssistTargetSensor.collectCombatWalkers` 在产出候选前统一调用策略过滤，避免准星直接消费未过滤航迹。协调器每 tick 读取生效配置；未新增 NBT、网络字段或数据包格式。
- **验证**：JUnit `11/11`；离线构建通过；三次清空 `run/world` 的完整 GameTest 均 `135/135`（19.76s、19.55s、19.48s）。新增 `combatWalkerLockIsOptInForAimAssistAndAutonomousFire` 核对默认 `false` 同时拒绝辅瞄与自律策略、内存切换 `true` 后允许并恢复；真实装配的 `assistTargetsOtherCombatWalkers` 核对关闭时传感器无战斗步行机候选且辅瞄不锁定，开启后由新建辅瞄器锁定该机体；`autonomous_walker_team_iff` 在显式允许步行机的策略下继续验证同队排除。实际客户端改配置、开火/停火观感仍待重启后实机确认。

### 弹道未解算诊断（0.0.45）

- **结构化原因**：`BallisticResolution` 区分 `FULL`、无待发弹、读取弹匣失败、非机炮弹药、空包或无弹体、弹体构造异常、弹种未验证、二次阻力、参数无效、炮材属性缺失、解算未收敛。`BallisticDiagnostic` 同时携带本次待发弹的注册 id；空弹匣保留原容器 id，读取失败时不修改弹匣。
- **只读展示链路**：站点把最近一次诊断随协调器读数发布到 `StationFireControlReadout`，再经既有 HUD 快照下发。中英文界面本地化枚举；当主要阻断原因为 `BALLISTICS_UNRESOLVED`、站点已准入且存在诊断时，第二行改为具体原因与待发弹 id（例如“空包或无弹体 · createbigcannons:autocannon_cartridge”），不被航迹/目标文本挤掉。未准入、保险锁定或其他阻断仍优先显示自身原因。
- **不改变开火判定**：诊断仅为展示和排障数据，不写存档、不参与授权、不改弹药/冷却/接管；未知弹种继续只跟踪、不请求开火。既有读数构造器与 wire 字段保留，新字段追加在火控站条目末尾；弹种 id 在网络层限制为 128 UTF-8 字节。
- **不增加每 tick 探测**：核验通过与拒绝的非空待发弹都按完整物品与组件、维度缓存诊断；空弹匣走快速空结果。服务端仅在未解算状态改变时输出告警，同一站点至少间隔 100 tick；HUD 仍即时更新。
- **验证**：JUnit `11/11`；三次清空生成世界后的完整真实装配 GameTest 均 `133/133`（23.65s、21.18s、19.56s），新增真实空包机炮场景保持 1 发实弹不消耗并给出 `NO_PROJECTILE` 和待发弹 id，三轮各只记录一条限频告警；其它 132 项无回归。客户端文字观感与不同分辨率下的截断仍待实机确认。

### 自律火控：同队驾驶员战斗步行机排除（0.0.46）

- **判定对象**：只对自律火控目标分配增加一条规则。目标必须是另一台战斗步行机，且当前确实有玩家直接乘坐本模组控制椅座位、该座位对应的椅子解析到目标步行机；若该驾驶员与开火步行机当前驾驶员的计分板队伍同名，则目标不可被分配。目标无驾驶员、驾驶员无队伍、属于其他队伍，或只是另一名同队玩家坐在别的步行机上，都不会被误排除。
- **驾驶员身份来自实际乘坐**：`ActiveCombatWalkerPilotResolver` 只读当前在线玩家的直接车辆、座位位置、控制椅方块实体与步行机链接，不把“10 tick 内发过瞄准/开火包”当作驾驶员。开火方也优先采用实际就座驾驶员，找不到时才回退到最近认证输入；输入身份和开火回执收件人不变。控制椅→步行机的解析抽到 `ControlChairBlockEntity.resolveWalker`，HUD、权限与 IFF 共用。
- **只影响自律火控**：协调器只在自律目标扫描、准入前候选过滤和每 tick 分配复验中调用 `isEngageableForAutonomous`。辅瞄仍用原策略。座位、驾驶员或队伍变化会在下一次自律复验时重新判定；没有新增 NBT、网络包或开火权限，原有的保险、IFF、射程、视线、对准、弹药与射速门禁全部保留。
- **验证**：JUnit `11/11`；三次清空生成世界后的完整真实装配 GameTest 均 `134/134`（19.70s、19.18s、19.65s）。新增 `autonomous_walker_team_iff` 用例使用真实控制椅方块与座位、玩家替身，核对同队实际乘员被排除、异队/无队伍/开火方无队伍/无人目标/别的步行机驾驶员仍可交战，以及普通辅瞄策略不变。真实多人客户端切换队伍与上下座的联机观感仍待实机确认。

### NeoForge 21.1.248 兼容性

- 实际整合包运行 NeoForge `21.1.248`。`0.0.43` 元数据要求最低 `21.1.268`，会在模组加载前被 FML 拒绝。
- `0.0.44` 将开发/测试运行时与元数据下限统一为 `21.1.248`，范围 `[21.1.248,21.2)`；在该版本上重新构建并通过 JUnit `9/9`、三次连续完整真实装配 GameTest 各 `132/132`，而不是仅放宽版本声明。

## 已验证的依赖组合

模组元数据对紧耦合依赖设置了实测版本范围。升级其中任何一项都应先更新锁文件、运行构建与完整测试，再调整范围。

| 组件 | 实测版本 | 元数据范围 | 说明 |
|---|---:|---:|---|
| NeoForge | 21.1.248 | `[21.1.248,21.2)` | 开发、GameTest 与目标整合包运行时 |
| Create | 6.0.10 | `[6.0.10,6.1)` | 包含 Ponder / Flywheel 运行时链 |
| Create Big Cannons | 5.11.7 | `[5.11.7,5.11.8)` | 飞行类名、弹道属性与 Mixin 注入点强耦合 |
| Sable | 2.0.6 | `[2.0.6,2.1)` | 运行时自带 Sable Companion 1.6.0、Rapier 2.0.6、Veil 4.3.2 |
| Let It Walk! | 1.0.0 | `[1.0.0,1.1)` | 核心前置，All Rights Reserved，不随本仓库分发 |
| Dashpanels | 2.1 | `[2.1,3.0)` | required；Let It Walk! 同样声明为必需 |
| Create Offroad | 1.3.2 | `[1.3.2,1.4)` | optional，运行时存在时启用 |
| Sable Life | 0.1.518 | `[0.1.518,0.2)` | optional，运行时存在时启用 |

## 获取依赖

第三方 JAR 受各自许可证约束，不提交到本仓库。`dependencies.lock.json` 固定了每个文件的路径、大小、SHA-256 与来源：

- Modrinth 与 Maven 制品：`fetchDependencies` 从锁文件中的不可变 URL 下载并校验。
- Sable 自带的嵌套 JAR：从锁定版本的 Sable JAR 中提取并校验。
- 重复出现在 `libs/` 与 `testlibs/` 的同一制品：从已校验的 `libs/` 副本复制并再次校验。
- 私有或未提供直接下载地址的制品：从受控制品库读取。通过 Gradle 属性 `cbwArtifactRepository=/absolute/path` 或环境变量 `CBW_ARTIFACT_REPOSITORY` 指定仓库根目录。

受控制品库至少需要以下相对路径（本机示例仓库位于仓库目录之外）：

```text
libs/let_it_walk-1.0.0.jar
libs/offroad-1.3.2.jar
libs/sablelife-neoforge-1.21.1-v0.1.518.jar
libs/simulated-1.3.2.jar
```

这些文件必须与锁文件中的大小和 SHA-256 完全一致。Let It Walk! 的元数据声明为 All Rights Reserved，是单独的必需前置，不应上传到公开仓库或公开发布包。

```powershell
$env:CBW_ARTIFACT_REPOSITORY = "C:/Mod develop environment/CombatWalkers-artifacts"
.\gradlew.bat fetchDependencies
.\gradlew.bat verifyDependencies
```

Linux/macOS 使用 `./gradlew`。只读校验可单独运行 `verifyDependencies`。

## 构建与测试

```powershell
.\gradlew.bat build
.\gradlew.bat test
.\gradlew.bat runGameTestServer
```

验证规则：

- `test` 运行标准源码集中的 JUnit 纯逻辑测试，不再是没有测试源的 `NO-SOURCE`。
- `runGameTestServer` 每次自动删除且只删除生成的 `run/world`，然后从干净世界运行真实装配测试。
- 发布前运行 `tools/verify-release.ps1`，连续三次构建并运行干净世界 GameTest，报告保存到 `build/verification/`。
- 生产 JAR 不包含 GameTest 类、测试辅助类或测试结构模板。

## 本机配置

仓库内不保存个人 JDK 路径、代理、信任库或本地镜像清单。需要覆盖时放在仓库外的 Gradle 用户目录 `gradle.properties`、init 脚本或环境变量中。标准构建只依赖 Java 21 toolchain 与锁定的依赖。

本机若使用离线镜像，只需在 `GRADLE_USER_HOME/gradle.properties` 保留本机的 `org.gradle.java.home`、代理或 NeoForm 清单覆盖；这些设置不属于项目源码。

## 源码布局

| 路径 | 用途 | 进入生产 JAR |
|---|---|---:|
| `src/main/java` | 模组生产代码 | 是 |
| `src/main/resources`、`src/main/templates` | 运行资源与元数据 | 是 |
| `src/test/java` | JUnit 纯逻辑测试 | 否 |
| `src/gametest/java`、`src/gametest/resources` | 真实装配 GameTest 与结构模板 | 否 |

## 许可证

本项目代码按根目录 `LICENSE` 的 MIT 许可证发布。随游戏运行的第三方模组、本地依赖与 `libs/`、`testlibs/` 中的 JAR 不包含在本项目的 MIT 授权范围内，各自遵循其原许可证。
