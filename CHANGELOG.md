# Changelog

## 0.0.43 — 审查修复候选版（尚未发布、尚未部署）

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
