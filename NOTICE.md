# 第三方来源与致谢

Kmeext 以 GPL-3.0-or-later 发布。下表列出参考或引用的项目及其许可证。

| 项目 | 许可证 | 使用方式 |
| --- | --- | --- |
| [libxposed/api](https://github.com/libxposed/api) | Apache-2.0 | 依赖库 |
| [libxposed/service](https://github.com/libxposed/service) | Apache-2.0 | 依赖库 |
| [Realm Java SDK 10.19.0](https://github.com/realm/realm-java/tree/v10.19.0)（含 Realm Core） | [Apache-2.0](https://www.apache.org/licenses/LICENSE-2.0) | 管理器写入 Kmeer 主题文件 |
| [LuckyPray/DexKit](https://github.com/LuckyPray/DexKit) | Apache-2.0 | 依赖库 |
| [HaperWu/ModernQQ](https://github.com/HaperWu/ModernQQ) | GPL-3.0 | 参考实现 |
| [Johnny520/wcx](https://github.com/Johnny520/wcx) | GPL-3.0 | 参考实现 |
| [Blankeer/MDWechat](https://github.com/Blankeer/MDWechat) | GPL-3.0 | 参考实现 |
| [Ujhhgtg/WeKit](https://github.com/Ujhhgtg/WeKit) | GPL-3.0 | 参考实现 |
| [Ql1121/Wex](https://github.com/Ql1121/Wex) | GPL-3.0 | 参考实现 |
| [liuran001/WeChat-LiquidGlass](https://github.com/liuran001/WeChat-LiquidGlass) | MIT | 参考实现 |
| [DONGDERS/SuperLiquid](https://github.com/DONGDERS/SuperLiquid) | MIT | 参考实现 |
| [HaperWu/qqmoremd](https://github.com/HaperWu/qqmoremd) | 未声明 | 仅研究思路，不复制代码 |
| [cinit/QAuxiliary](https://github.com/cinit/QAuxiliary) | GPL-3.0 附加 EULA | 仅研究思路，不复制代码 |
| Kmeer 主题系统 | 闭源，Kmeer 作者许可移植部分代码及分发指定素材 | 主题格式与效果兼容导入，以及兼容底包 |

Realm Java SDK 的 [Apache-2.0 许可文本](app/src/main/assets/licenses/realm-java-LICENSE.txt) 和 [Realm Core 13.26.0 上游第三方声明](app/src/main/assets/licenses/realm-core-THIRD-PARTY-NOTICES.txt) 随源码及 APK 的 `assets/licenses/` 目录分发。

逐文件的引用记录在 `docs/research/provenance.md`。

`themes/kmeer.compat.*` 的素材来自 Kmeer 适配 3.14.4 默认资源库，经 Kmeer 作者许可随 Kmeext 分发。这些素材的著作权与许可仍由原作者保留。用户导入的第三方主题素材归各自的原作者所有。

## Kmeext 与二次打包的区别

Kmeext 是基于 libxposed API 的 Xposed 模块，在运行时为官方客户端叠加视觉层。它**不修改、不重新打包、不重新签名** QQ 或微信的 APK，不关闭宿主的热补丁，不实现任何签名校验绕过或服务端风控对抗。宿主应用保持官方原版与官方签名。Kmeext 只做界面美化，不改动功能、消息处理或网络行为。使用第三方 Xposed 框架有其自身风险，请用户自行评估。

部分 Kmeer 显示参数转换和宿主布局代码移植自 Kmeer（`red.lolita.aoba`），经 Kmeer 作者许可。 这些移植内容所依据的原始代码著作权归 Kmeer 原作者所有。
