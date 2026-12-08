# Round 3 视觉矩阵复测

合并提交 `9be3ca8` 的 1,404 个场景全部重跑，1,396 个通过，8 个失败，共 8 条发现。公开场景 1,188 个由 GitHub CI 复测，发行样本 216 个在宿主以报告模式复测。两部分的场景标识均与上一轮逐一核对。

| 车道 | 场景 | 通过 | 失败场景 | 发现 | 公开清单 |
| --- | ---: | ---: | ---: | ---: | --- |
| QQ 导航 | 810 | 802 | 8 | 8 | [QQ 导航](remaining-qq-nav-public.tsv) |
| QQ 聊天 | 162 | 162 | 0 | 0 | [QQ 聊天](remaining-qq-chat-public.tsv) |
| 微信 | 432 | 432 | 0 | 0 | [微信](remaining-wechat-public.tsv) |
| 合计 | 1,404 | 1,396 | 8 | 8 | |

[各规则计数](counts.tsv) · [车道计数](groups.tsv)

公开剩余为 Hana 深色滚动的首页和首页菜单各一条 V12，均在主题往返后出现像素差异。发行样本剩余 6 条 V1，分布在浅色联系人 2 条、登录 3 条、转发 1 条。发行样本的逐条清单 `remaining-local.tsv` 和原始报告 `matrix-local/local/` 保存在宿主工作树的本目录下。

| 合并分支 | 来源提交 | 合并提交 | Modern Debug Kotlin 编译 | 定向测试 |
| --- | --- | --- | --- | ---: |
| `fix5/misc` | `580ab41` | `e6f948c` | 通过 | 12 通过 |
| `fix5/home-text` | `3857d18` | `29aee6e` | 通过 | 105 通过 |
| `fix5/home-chrome` | `9c54e67` | `9be3ca8` | 通过 | 6 通过 |

CI 首次运行在下载 Robolectric 依赖时收到 HTTP 429。重试通过全量单测、Debug 和无签名 Release 构建，视觉门禁因 2 个公开场景失败。公开 JSON 已上传到该运行的 `visual-lint` 产物。 [GitHub CI 第二次运行](https://github.com/kazewwk/velum/actions/runs/48126291832/attempts/2)

以上为自动检查结果。Claude 已登记的作者图标改色、芙兰菜单入口、列表末行渐隐丢失和二楼半开露出原生标题栏，由后续工单处理。
