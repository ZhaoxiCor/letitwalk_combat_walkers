# Let It Walk! Combat Walkers

为 Let It Walk! 添加可驾驶战斗步行机、控制椅、武装站点、武器代理、训练武器与 CBC 火控适配的 NeoForge 模组。

## 当前基线

- Minecraft：`1.21.1`
- NeoForge：`21.1.268`
- Java：`21`
- 模组版本：`0.0.43`（审查修复候选版，尚未正式发布或部署）
- 当前验证：离线构建通过；JUnit `3/3`；清空测试世界后的完整 GameTest `132/132`
- 构建产物：`build/libs/letitwalk_combat_walkers-0.0.43.jar`
- SHA-256：`4658848FA7876F31676EA8E2C6B8100F18D67CC90C2223937EE1B7A8D8796C9D`

当前状态以本文件、`CHANGELOG.md` 和最近的 CI/本地发布门禁记录为准。`docs/` 中的阶段记录保留历史上下文，其中旧版本号和旧测试数字不代表当前基线。

## 已验证的依赖组合

模组元数据对紧耦合依赖设置了实测版本范围。升级其中任何一项都应先更新锁文件、运行构建与完整测试，再调整范围。

| 组件 | 实测版本 | 元数据范围 | 说明 |
|---|---:|---:|---|
| NeoForge | 21.1.268 | `[21.1.268,21.2)` | 开发与 GameTest 运行时 |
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
