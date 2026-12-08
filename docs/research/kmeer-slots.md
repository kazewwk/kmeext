# Kmeer 主题槽位与 Kmeext 路径对照

依据 Kmeer 兼容资料包（适配 3.14.4 / QQ 9.3.70）中两套样本主题六个变体出现的全部 189 个标识（186 个功能项 + 3 个说明项）整理。用途：确认 Kmeext 主题格式（`docs/THEME_FORMAT.md`）覆盖 Kmeer 的全部可调项，并给想迁移自己作品的主题作者一张对照表。本表只列名称与语义，不含任何素材。

记号：✅ 已有对应路径；➕ 本次为对标新增的路径；⛔ 有意不支持（附原因）。Kmeext 路径省略 `theme.json` 顶层，`icons.*` 指第 3.7 节图标键。

## 背景与动态背景

| Kmeer 标识 | 语义 | Kmeext 路径 | 状态 |
| --- | --- | --- | --- |
| `home_main_bg_1` / `.mode` | 主页静态背景与显示方式 | `surfaces.main.background`（image，`scale`/`anchor`） | ✅ ➕`scroll` |
| `chat_main_bg_1` / `.mode` | 聊天静态背景 | `surfaces.chat.background` | ✅ |
| `side_main_bg_1` / `.mode` | 侧栏静态背景 | `surfaces.drawer.background` | ✅ |
| `other_main_bg_1` / `.mode` | 其他页面背景 | `surfaces.other.background` | ➕ |
| `home_anim_bg` / `_vol` / `.mode` | 主页视频背景、声音开关、12 种对齐缩放 | `surfaces.main.background`（video，`volume`、`scale`+`align`） | ✅ ➕`volume`、`inside` |
| `chat_anim_bg` / `_vol` / `.mode` | 聊天视频背景 | `surfaces.chat.background`（video） | ✅ |
| `side_anim_bg` / `_vol` / `.mode` | 侧栏视频背景 | `surfaces.drawer.background`（video） | ✅ |
| `chat_main_bg_sp` + `chat_sp_bg_key` / `.mode` | 聊天彩蛋背景与触发关键词 | `surfaces.chat.special[]` | ➕ |
| `splash_main_bg` | 启动页背景 | `surfaces.splash.background` | ➕ |
| `splash_logo_ico` | 启动页标志 | `surfaces.splash.logo` | ➕ |
| `splash_login_ico` | 登录按钮图 | `surfaces.splash.loginButton` | ➕ |
| `other_bar_color` / `other_float_bg` / `other_bar_font_color` | 其他页面状态栏底色和图标颜色 | `surfaces.other.statusBar`，转换时同步到 `surfaces.secondary.statusBar` | ✅ QQ 群助手、转发记录使用同一设置，`1` 是白色图标（`light`），`0` 是深色图标（`dark`） |
| `blur_bg_other` | 其他页原图模糊 | `surfaces.other.background` 的 Kmeer 模糊，实验室覆盖为 `kmeerLab.blur.other` | ✅ QQ 只在使用 QzsBG 的群助手与转发记录读取。 |
| `home_float_img` / `chat_float_img` / `side_float_img` | 各页漂浮物 | `effects.particles[]`（`preset: float`，`sprites`，`surfaces`，`sensor: gyro`） | ✅ ➕`float`、`sensor` |

## 主页与会话列表

| Kmeer 标识 | 语义 | Kmeext 路径 | 状态 |
| --- | --- | --- | --- |
| `home_top_height` | 主页顶部区域高度 | `layout.main.headerHeight` | ➕ |
| `home_lr_margin` | 列表左右边距 | `layout.main.listInset` | ➕ |
| `flan_home_list_h_fix` | 列表纵向修正 | `layout.main.listOffset` | ➕ |
| `home_layout_mode` | 布局模块内的版式变体 | 由底包的 `layout` + `decorations` 组合表达 | ✅（以数据表达） |
| `home_top_menu_at_right` | 顶部按钮靠右 | `layout.main.menuAtRight` | ➕ QQ 按可识别原菜单按钮布局 |
| `home_top_bg_card` / `home_card_bg` | 顶部卡片底图、通用卡片 | `decorations.main[]`、`components.card.background` | ➕ / ✅ |
| `home_top_ico_logo` / `_user` / `_search` | 顶部标志、头像入口、搜索 | `icons.titleBar.logo` / `titleBar.avatarFrame` / `titleBar.search` | ➕ |
| `home_head_ico_frame` | 主页头像底板 | `icons.homeHeader.avatarFrame` | ✅ 位于原生头像下方 |
| `home_tab_ico_xx` / `_lxr` / `_kj` | 底栏消息、联系人、动态图标 | `icons.tab.message` / `tab.contacts` / `tab.discover` | ➕ |
| `home_tab_ico_open` | 悬浮底栏展开按钮 | `icons.tab.expand` + `layout.main.floatingTabButton` | ➕ 原标签页控件仍接收点击 |
| `home_popmenu_ico_xx/lxr/kj/scan/mod/set/open` | Kmeer 芙兰菜单的图标 | `icons.tab.flan*`、`icons.tab.expandFlan`、`icons.popup.scan` | ✅（芙兰导航，扫码素材也供 QQ 加号菜单使用） |
| `home_pop_menu_bg` / `_textcolor` | 弹出菜单底图与文字 | `components.popupMenu` | ➕ |
| `home_msgbox_ico` / `home_msgbox_ico_unmsg` | 消息盒子图标、未读红点 | `icons.list.unreadDot` | ➕ |
| `home_item_title_textcolor` / `_time_textcolor` / `_content_textcolor` / `_excontent_textcolor` | 会话标题、时间、摘要、高亮摘要文字色 | `components.listItem.titleColor` / `timeColor` / `contentColor` / `extraColor` | ➕ |
| `home_item_time_bg` | 时间标签底色 | `components.listItem.timeBackground` | ➕ |
| `home_item_tipsbg_sl` / `_tipstextcolor_sl` / `_ql` | 未读角标（普通 / 免打扰）配色 | `components.listItem.badge.*` | ➕ |
| `home_item_topico_text` / `_textcolor` / `_bg` | 置顶会话自定义标签 | `components.listItem.tag` | ➕ |
| `home_item_bg_top` | 置顶会话行底图 | `components.listItem.pinnedBackground` | ✅ 转换器独立输出。QQ 按置顶状态选择，花翼、芙兰、甜物语沿用页卡与透明行。 |
| `home_msgbox_bg` | 消息盒子行底图 | `components.listItem.messageBoxBackground` | ✅ 转换器独立输出。QQ 识别消息盒子行后优先于置顶底图选择。 |
| `home_item_ico_top` | 置顶标记图标 | `icons.list.pinned` | ➕ |
| `home_item_menusc_bg` / `menuwd` / `menuzd` 及 `_textcolor` | 左滑删除 / 标为未读 / 置顶按钮 | `components.listItem.swipe.delete` / `markUnread` / `pin` | ➕ |

## 聊天页

| Kmeer 标识 | 语义 | Kmeext 路径 | 状态 |
| --- | --- | --- | --- |
| `chat_top_height` | 聊天顶部区域高度 | `layout.chat.headerHeight` | ➕ |
| `chat_titlebar_bg` / `chat_title_bg` | 聊天顶栏底图 / 底色 | `components.titleBar.background`（聊天页可用 `apps.qq` 或页面级覆盖） | ✅ |
| `chat_title_text_color` | 标题文字色 | `components.chatTitle.textColor` | ➕ |
| `nick_text_color` / `ex_nick_text_color` | 群昵称、附加称号文字色 | `components.chatTitle.nickname` / `nicknameExtra` | ➕ |
| `chat_titlebar_ico_back` / `_backun` / `_menu` | 返回、带未读数返回、菜单 | `icons.titleBar.back` / `backUnread` / `menu` | ➕ |
| `chat_titlebar_ico_typezx/ys/tg/wr/qw/sr/qt` | 在线 / 离开 / 听歌 / 勿扰 / Q 我 / 输入中 / 其他 | `icons.chatStatus.online/away/listening/dnd/qme/typing/other` | ➕ |
| `chat_unmsg_bg` / `_textcolor` / `chat_unmsg_ico` / `chat_unmsg_text_color` | 未读消息提示条 | `components.chatTips.unread`、`icons.chatTips.unread` | ➕ |
| `chat_newmsg_bg` / `_textcolor` / `chat_newmsg_ico` | 新消息提示条 | `components.chatTips.newMessage`、`icons.chatTips.newMessage` | ➕ |
| `bubble` / `bubble_my` | 对方 / 自己气泡（NinePatch） | `components.bubble.peer.image` / `self.image` | ✅ |
| `bubble_press` / `bubble_my_press` | 按压态气泡 | `components.bubble.*.pressedImage` | ➕ |
| `bubble_text_color` / `bubble_text_color_my` | 气泡文字色 | `components.bubble.*.textColor`（可为状态对象） | ✅ ➕状态 |
| `chat_menu_list_bg` | 消息长按菜单底色 | `components.messageMenu.background` | ➕ |
| `chat_morepanel_bg` | 更多面板底色 | `components.morePanel.background` | ➕ |
| `chat_card_bg` | 聊天卡片 | `components.card.background` | ✅ |
| `chat_input_bg` | 输入栏底图 | `components.inputBar.background` | ✅ |
| `chat_edit_bg` / `chat_edit_text_color` / `chat_edit_hint_text_color` / `chat_edit_hint_text` | 输入框底图、文字色、占位文字色、占位文字 | `components.inputField.*` | ➕ |
| `chat_input_ico_menuyy/xc/xj/hb/bq/gd/menuon` | 语音、相册、相机、红包、表情、更多、面板开关 | `icons.input.voice/album/camera/redPacket/emoji/more/panel` | ➕ |
| `chat_input_ico_send` / `_sendun` | 发送 / 不可发送 | `icons.input.send`（`normal`/`disabled`） | ➕ |
| `chat_panel_ico_yy/sp/wj/sc/ty/pm/sq/kt/zz/wz` | 更多面板各条目 | `icons.panel.<宿主条目>` | ➕ |

## 侧栏

| Kmeer 标识 | 语义 | Kmeext 路径 | 状态 |
| --- | --- | --- | --- |
| `side_layout_mode` | 侧栏版式变体 | 底包 `layout.drawer` + `decorations.drawer` | ✅（以数据表达） |
| `side_top_bg_card` / `side_menu_bg_top` | 顶部卡片、昵称卡片 | `decorations.drawer[]`、`components.drawerPanel.profileCard` | ➕ |
| `side_menu_bg_0/1/2` | 菜单分组底色 | `components.drawerPanel.menuBackgrounds[]` | ➕ |
| `side_center_bg_menu` / `side_bottom_bg_menu` / `side_bottom_bg_up` | 中部、底部菜单底图 | `components.drawerPanel.bottomBar`、`menuBackgrounds[]` | ➕ |
| `side_menu_text_color` / `side_name_text_color` | 菜单、昵称文字色 | `components.drawerPanel.menuTextColor` / `nameTextColor` | ➕ |
| `side_top_ico_headbg` / `side_bottom_ico_headbg` | 抽屉顶部与底部头像底板 | `icons.drawer.avatarFrame` / `icons.drawer.footerAvatarFrame` | ✅ 分槽导入，位于已识别的 QQ 头像下方。 |
| `side_top_ico_back` / `_lab` / `_clockin` / `_clockun` | 返回、实验室、已打卡、未打卡 | `icons.drawer.back` / `icons.drawer.lab`/ `drawer.checkedIn` / `drawer.checkIn` | ➕ |
| `side_bottom_ico_set/help/qun/qb/wj/sc/scan` | 设置、帮助、群聊、钱包、文件、收藏、扫码 | `icons.drawer.settings/help/groups/wallet/files/favorites/scan` | ➕ |
| `side_bottom_ico_mod` / `side_top_ico_mod` | Kmeext 管理器入口 | `icons.drawer.mod` / `icons.drawer.modTop` | ➕ |

## 联系人、二级页、设置页、对话框

| Kmeer 标识 | 语义 | Kmeext 路径 | 状态 |
| --- | --- | --- | --- |
| `lxr_item_textcolor` | 联系人条目文字 | `components.contacts.itemTextColor` | ➕ |
| `lxr_top_bg_item` / `lxr_top_item_textcolor` | 联系人顶部卡片与文字 | `components.contacts.topCard` | ➕ |
| `lxr_top_ico_newfriend` / `_hidelxr` / `_right` | 新朋友、群通知、箭头 | `icons.contacts.newFriend` / `groupNotice` / `arrow` | ➕ |
| `qzs_item_bg` / `qzs_top_ico_left` / `_right` | 二级页（群助手等）条目底图与顶部图标 | `components.secondary.itemBackground`、`icons.secondary.left/right` | ➕ |
| `setting_item_bg` | 设置页条目底图 | `components.settingsPage.itemBackground` | ➕ |
| `setting_top_ico_left` / `setting_item_ico_*` | 设置页返回与条目图标 | `icons.settings.arrow` / `icons.settings.item.*` | ➕ |
| `setting_top_ico_headbg` | 设置页头像底板 | `icons.settings.avatarFrame` | ✅ 转换器输出专用槽位，QQ 识别设置头像后绑定。 |
| `dialog_bg` / `dialog_line` / `dialog_close` | 对话框底图、分割线、关闭按钮 | `components.dialog.background` / `divider`、`icons.dialog.close` | ➕ |
| `dialog_button_1..4` / `dialog_button_textcolor` | 对话框按钮与文字 | `components.dialog.buttons[]` / `buttonTextColor` | ➕ |
| `dialog_title_textcolor` / `dialog_content_textcolor` | 标题与正文文字 | `components.dialog.titleColor` / `contentColor` | ➕ |
| `lab_top_ico_logo` / `lab_top_bg_edit` | Kmeer 实验室页 | — | ⛔ Kmeer 自有页面 |

## 其他

| Kmeer 标识 | 语义 | Kmeext 路径 | 状态 |
| --- | --- | --- | --- |
| `ring_1` / `ring_10000` / `ring_10001` / `ring_10002` | 来电铃声媒体 | `effects.audio`，实验性，宿主播放待接 | 格式可表示，发行文件缺媒体时记录缺失 |
| `#`、`#1`、以 `#` 开头的说明 | 作者注释 | JSON 注释（`//`） | ✅ |

## 兼容底包与微信视图

| Kmeer 素材或设置 | 生成的微信槽位 |
| --- | --- |
| `home_main_bg_1`、`chat_main_bg_1` 与对应视频、模式和海报 | `surfaces.main.background`、`surfaces.chat.background` |
| `home_float_img`、`chat_float_img` | `effects.particles`，按主页或聊天页投放 |
| `bubble*`（对方、自己、按下态及文本色） | `components.bubble.peer`、`components.bubble.self` |
| 主页角标主色、会话标题主文本色 | `tokens.color.accent`、`tokens.color.textPrimary` |
| 昵称、聊天标题、列表标题、时间和预览文字 | `components.chatTitle`、`components.listItem` 的对应颜色 |

QQ 底包还将 `home_top_card_bg` 与 `home_head_fg` 接入主页装饰，`home_item_bg_untop` 接入普通会话卡片，`home_menubtn_ico` 接入首页加号入口，`side_bar_bg_top` 接入抽屉资料卡，`side_card_bg_1–3` 与 `side_bar_card_1–3` 接入抽屉菜单组。各包的 `conversion-report.json` 逐条记录保全而尚未能显示的 ID。三段式搜索背景需要专属搜索栏背景槽位，抽屉单个动作背景和前景等需要更细的槽位。

## 第二阶段槽位的 QQ 绑定

以下八组以第二阶段的待接表为计数单位。QQ 第三轮已接七组，一组待接。需要具体宿主控件的字段只在找到对应角色时安装。

| 分组 | QQ 接线 | 条件与限制 |
| --- | --- | --- |
| 首页 | `layout.main.menuAtRight` 移动已识别的原菜单入口；`searchBar.left/center/right` 绑定 search getter 返回的返回、输入底层和取消/清空三个区域。 | 保留其他按钮的布局。部分 QQ 精简页没有三段搜索控件。 |
| 会话列表 | `pinnedBackground` 按原置顶态选择；`timeDivider` 分别接普通时间 View 和 `SingleLineTextView.ExtendText`；消息盒子读 `messageBoxBackground` 与 `list.unreadDotActive`；行标签与折叠按钮用 `list.unpinned/expand/collapse/expandBottom`。 | 消息盒子需命中行语义或类名，红点根据该行的原生角标计数。 |
| 抽屉 | `drawerPanel.foregroundStart/End`、`profileCardTop/Bottom`、`menuDivider` 绑定前景、资料卡上下区域和菜单分隔线；`actions` 按原生动作；尾箭头、展开、刷新使用 `icons.drawer`。 | 缺少独立原生动作的抽屉变体跳过该入口。 |
| 聊天输入与首页底栏 | `inputBar.buttonsBackground` 限于安全输入栏内的图标行；`icons.tab.expand` 驱动悬浮展开按钮。 | 竖式 Kmeer 模块保留原 QQ 展开的横向标签行。 |
| 聊天气泡 | `drawableInset` 作用于 Drawable 边界，按压状态传给实际气泡；按 self/peer 应用头像显隐；标题、昵称、头衔和文字链接用状态色。 | 语音和转写走相同的绑定与解除逻辑。 |
| 布局与装饰 | `preset/kmeerModule` 用于页面匹配；`collapsedListHeight`、折叠记忆和 `fadeUnit` 用于原列表；已合入的引擎使用 `topInsetWidthRatio` 和前景层。 | 精确位置仍需实机确认；装饰绘制保持集成实现。 |
| Media 与效果 | 短图锚点、Kmeer 视频、粒子和背景/彩蛋开关走现有引擎；QQ 使用从起始端累计的滚动进度；发送按钮成功执行原点击后触发 SEND。 | SEND 接线覆盖原发送按钮，键盘 IME 与其他发送入口未定位。 |
| 来电铃声 | 待接 `effects.audio["ring.*"]`。 | 缺少可信的原来电响铃/停止生命周期和 QQ 本地音频替换接口；不叠播第二条铃声。 |

QQ 实验室的「下拉进入小程序」保存在 `kmeerLab.display.pullDownMiniApps`，缺省为关闭。开启后沿用 QQ 原生二楼手势，二楼头部和小程序面板透明，保留原生刷新头颜色。Kmeer 主题的频道页由 QQ 原生渲染，空间入口优先打开 QQ 原生好友动态，路由不可用时使用 QQ 动态标签。

联系人、设置、群助手、转发记录及对话框继续走 `contacts.*`、`settingsPage.*`、`secondary.*`、`dialog.*`。QQ `QQCustomDialog` 当前定位到两个原生按钮，第三、四号槽保留数据。独立 QQ 空间动态的原生卡片没有经确认的 Kmeer 目标，群助手与转发历史覆盖的是资料包中 `QzsView/QzsBG` 的两个已知场景。

`scan_*` 的来源是 Kmeer 的 `ImportActivity`、`InstallActivity` 和主题扫描卡片，属于 Kmeer 管理页。QQ 加号菜单的扫一扫仍用独立的 `home_popmenu_ico_scan`。默认库的 `help_*`、`mod_*`、`theme_*`、`toast_*` 和实验室资源同样按管理界面归类并保全原字节。

## Kmeext 额外提供、Kmeer 没有的能力

毛玻璃与液态玻璃材质（四档降级）、渐变与动画渐变背景、幻灯片与侧滑换图、多层背景、视差动态壁纸、八种粒子预设与触摸迸发、页面过渡、头像形状与描边、字体替换、按会话背景、深色模式子对象、同一主题同时驱动 QQ 与微信、底包继承与按部位混搭、规则选择器、可视化编辑与实时预览。
