# Velum

开源的 QQ / 微信深度美化模块，基于现代 Xposed API（libxposed API 100），兼容 LSPosed 与 Vector。

> 开发中。架构、主题包格式与适配进度见 `docs/`。

## 目标

- 只在官方客户端上叠加视觉层，不改功能与交互逻辑
- 全局静态 / GIF / 视频背景、透明界面、毛玻璃与液态玻璃
- 气泡（含 NinePatch）、字体、文字颜色、头像、图标、顶栏、底栏、输入框等资源替换
- 粒子特效、动态壁纸、过渡动画与触摸反馈
- 底包 + 子主题、混搭与素材继承，ZIP 导入导出，实时预览与可视化编辑
- DexKit 动态定位混淆方法，适配 QQ NT 与新版微信
- GPU、内存与功耗控制，异常自动回退

## 许可证

GPL-3.0-or-later，见 [LICENSE](LICENSE)。第三方来源与致谢见 [NOTICE.md](NOTICE.md)。
