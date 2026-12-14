# 币通 · BiTong

Android 8.0 及以上的离线交易计划与盈亏记录工具。包名 `cn.bitong`，界面为简体中文，支持深色模式。应用无联网权限，无需账号，不接入交易所，不获取行情，也不发起交易或提现。

[下载 v1.1.0 APK](https://github.com/yitiaosg/BiTong/releases/download/v1.1.0/BiTong-1.1.0.apk) · [发布说明与校验文件](https://github.com/yitiaosg/BiTong/releases/tag/v1.1.0)

Android 12 及以上默认跟随系统动态配色，低版本使用蓝色主题。蓝色扁平图标支持 Android 13 及以上兼容桌面的主题图标。

v1.1.0 沿用 v1.0.0 签名。建议先导出备份，再直接覆盖安装。旧计划会保留原资产目标和历史记录，并用原先的本金、总期数及目标反算每期基准收益率，之后可无限期延续。新版可以读取 v1 备份，导出的 v2 备份需使用新版恢复。

## 使用

1. **新建计划**。输入名称、初始本金和计价单位（如 USDT 或 BTC）。从起始日开始，按日、多日（2–365 天）、周或自然月计算，无需设定截止日期或总期数。按月时始终以最初的日号为锚点。例如，1 月 31 日开局，2 月末开始第二期，3 月 31 日开始第三期。
2. **设定目标**。填写每期基准收益率，资产目标可留空。达标后仍可继续记录。「概览」显示历史及未来 30 期的盈亏曲线，「规划」向下滑动会持续加载后续周期。点击某期可指定收益率，清空即恢复默认。
3. **记录盈亏**。按时间顺序在「概览」输入整期扣费后的净盈亏，可附交易对或备注。无交易填 0，尚未开始的周期只能规划。已开始的周期可以提前结算。
4. **复盘**。轻触曲线查看各期数值，切换单期柱图。点选历史记录修正盈亏，最近一期可撤销。修改历史会重新计算后续余额，保留各期记录时的目标金额。
5. **切换与备份**。点击顶部计划名管理多个计划。应用私有目录保存本地 JSON，关闭系统云备份。卸载前请手动导出所有计划，明文备份应保存在设备安全位置。导入（单文件上限 16 MB）将追加计划，重复导入会产生副本。

## 计算口径

资产目标按**在投余额与累计锁盈之和**计算。锁盈是记账上的划分，不再参与复投或抵扣亏损。输入金额最多 8 位小数，盈亏以 Kotlin Float 单精度浮点数计算，金额和百分比四舍五入显示两位小数，编辑时显示存储值。浮点数约有 7 位有效数字，大额余额的末位可能存在精度误差。远期复利超出数值范围时会提示。

| 模式 | 目标收益的基数 | 盈利分配 |
| --- | --- | --- |
| 持续复利 | 每期期初在投余额 | 全部复投 |
| 固定盈利 | 始终为初始本金 | 全部锁定 |
| 混合 | 每期期初在投余额 | 1%–99% 复投，余下锁定 |

亏损从在投余额扣减。固定盈利即使实际余额减少，目标率仍以原本金为分母。在投余额用尽时暂停推算。每期亏损不能超过在投余额。

假设基数为 B，复投比例为 f，每期收益率为 r，经过 n 期，则预计总利润为 `B × ((1 + f × r)^n − 1) / f`。当 f 为 0 时为 `B × n × r`。

开启动态调整时，将截至下期末的基准累计利润减去当前实际累计盈亏，得到下期需要的盈利。超额时最低为 0。手动指定的收益率优先，差额顺延到下一未指定周期。关闭动态调整后，未指定的周期按原基准收益率计算。

例如，初始 1,000 USDT，持续复利每期 10%，第二期末的基准累计利润为 210 USDT。第一期实际亏损 100 USDT 时，第二期的计划盈利为 310 USDT，即约 34.44%。这只是目标推算，请独立评估风险。

## 构建与测试

使用 JDK 21、Android SDK Platform 36、Build Tools 35.0.0。首次构建和 Robolectric 测试需下载依赖。应用本身不依赖网络。

```sh
./gradlew testDebugUnitTest assembleRelease
```

未签名文件位于 `app/build/outputs/apk/release/app-release-unsigned.apk`。以同一密钥签名才能覆盖安装。使用 Android SDK 的 `apksigner`，按提示输入密码，密钥及密码文件均应保存在仓库外。

```sh
apksigner sign --ks /path/to/BiTong-release.jks --ks-key-alias bitong \
  --out BiTong.apk app/build/outputs/apk/release/app-release-unsigned.apk
apksigner verify --verbose --print-certs BiTong.apk
```

## 来源

底栏、开关、滑块适配自 [账易](https://github.com/yitiaosg/ZhangYi/tree/a0ad89d19d3465dd3c98c022d14fecc85d01fa59) 的 LiquidControls 和 liquid 目录，包名调整为 cn.bitong。使用 [AndroidLiquidGlass](https://github.com/Kyant0/AndroidLiquidGlass/tree/896a94a3ade1cc1a940b92365f942a34971fecda) 的 backdrop 1.0.6、shapes 1.2.0。Android 版本和图形硬件会影响玻璃折射的可用效果。许可及原作者声明见 [licenses](app/src/main/assets/licenses)。启动图标由 Image 生成。
