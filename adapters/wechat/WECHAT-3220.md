# WeChat 8.0.80 rendering fixture

The fixture is an original layout with fictional labels and icons. It exercises the WeChat adapter, protected hook callbacks, real theme resolution and bundle loading, and the engine decorator in Robolectric native graphics. It draws a bitmap locally. No APK resources or application implementation are included.

## Layout facts

The APK reported `com.tencent.mm`, version name 8.0.80, version code 3220 and target SDK 34. Resource references below can be inspected with `aapt2 dump resources` and `aapt2 dump xmltree --file <path> <apk>`.

| Area | 3220 evidence used in the fixture |
| --- | --- |
| Launcher | `r/p/bxp.xml` contains a match-parent `FrostedContentView` with a null resource background. `r/p/bvn.xml` contains `MainUIView`, a separately drawn gradient view and a match-parent `ConversationListView`. The launcher surface color reference `0x7f060008` resolves to `#EDEDED` in day and `#111111` in night. `0x7f06000C` is white in day and `#191919` in night. |
| Bottom tabs | `r/p/by5.xml` and `r/p/by6.xml` contain the native `TabIconView` with a 28dp square and a separate label `icon_tv`. `LauncherUIBottomTabView` sets both its root and its inner horizontal strip to `0x7f06000A` (day `#F7F7F7`, night `#1E1E1E`). Its layout updates a separate frosted surface. The frosted draw tint `0x7f060171` resolves to `#D1F6F6F6` and `#ED232323`. The four tab hit targets remain native. |
| Chat | `r/p/ss.xml` defines the full chat layout with `ChattingContent`, `MMChattingListView` and `ChatFooter`. `r/p/t2.xml` contains a full-size `ChattingImageBGView` and independent dim overlay. The ordinary chat surface references the launcher day and night grays, while the input area uses the tab strip day and night grays. `r/p/by_.xml` shows `MMNeat7extView` and separate reply metadata. `r/p/u2.xml` and `r/p/u3.xml` show the file container and metadata with 8dp vertical padding on the body. |
| Contacts and Discover | The contacts fragment uses `r/p/df.xml`, a recycler and an alphabet scroller in a frame. Discover is a tab preference list with the added region in `r/p/bad.xml`. |
| Me | `r/p/dvi.xml` contains `ProfileDispatchTouchEventLayout`, a pull-down list, and the profile overlay slot. The profile spacing uses the 96dp and 128dp sizes `0x7f070A60` and `0x7f070A5F`. The empty toolbar exists separately from the profile content. |

The fixture uses an 891dp-tall portrait viewport, a 56dp title and tab area, and 24dp status and gesture bands. It approximates row sizes, glyphs, host canvas blur, and keyboard and fragment transitions. The callback backend models the discovered hook boundaries; it does not run WeChat dex. Real-device evidence is needed for finder invocation rates, original hardware blur, and per-ROM window insets.

## Capture

Set `KMEEXT_WECHAT_SHOT_PHASE=before` at the baseline or `after` at the verification revision. Run `:adapters:wechat:testDebugUnitTest --tests '*WechatScreenshotTest*'`. Set `KMEEXT_KMEER_SAMPLES` to the user sample directory to include Miku. Optionally use `KMEEXT_WECHAT_MIKU_THEME` for the already converted no-floating variant from that sample. To prepare it with the project converter, run `:core:kmeer:run --args='convert <sample.zip> <ignored-output-dir> --base-dir themes'` and point to the variant directory containing its manifest. PNGs and trace logs go to `.collab/shots/wx/`.

## Finder and pull-down panel

DexKit 2.3.1 found 37 of the previous 39 queries on Tencent-signed 8.0.80 (3220). The APK used here has SHA-256 `c35a05d5c13bd43cf1f7ff42c13fab070d21509ab2e233596f776d1afcae52f5`. The revised catalogue finds [39 of 40](src/test/resources/finder-snapshots/3220.json).

- `list.conversation.recycler` has no candidate. The 3220 launcher layout uses `ConversationListView`, with rows bound by `cp5.a1.getView`. The legacy ListView hook and visible-row pass continue to apply the row theme. A host variant that introduces a different RecyclerView adapter needs a separate binding anchor for newly recycled rows.
- `DynamicBgContainer` extends FrameLayout without declaring `onDraw` or `dispatchDraw`. It owns a gradient and optional GL child. `transparent.dynamicContainer` resolves the container directly and removes the need to hook ViewGroup drawing for this panel.
- `TaskBarContainer` inflates `r/p/cxv.xml` and `r/p/cxw.xml`. The first contains the title TextView (`0x7f0a0473`) and the TaskBarView list (`0x7f0a0474`). The second contains the native painted bottom. The mini-program holder uses separate ImageView and TextView members for the icon and name. The section header layout `r/p/rq.xml` uses a TextView (`0x7f0a6a4a`). The adapter updates visible panel TextViews and leaves the loaded app icon drawables in their native views.
- `setBgColor(int)` supplies the two directional bounce colors. On 3220 those drawables are applied to the view resolved by `panel.bounceBackdrop`. The panel path replaces the visible backing when the panel is open and restores the native drawables on close or theme change.

The panel keeps the active homepage wallpaper behind a theme surface color at 70% in dark mode and 78% in light mode. App names and headings are checked against the same surface over white and black wallpaper pixels. The fixture exercises the three reveal heights, the foreground click targets, theme teardown, and return to native tab navigation. Device testing is still needed for the actual drag controller, GL composition and server-selected layout.

## Lab settings

WeChat reads `kmeerLab` from the published bundle. The viewport fades are pixel lengths. Bubble margins adjust drawable bounds in dp, including negative offsets. Avatar changes are based on the message's confirmed send direction and restored on rebind. The wallpaper toggle preserves the native chat image. The Gaussian switch applies to static wallpaper layers, while foreground artwork and animated or video backgrounds retain their rendering path. Easter egg reversal swaps the resolved theme's primary and matching special art. Kmeer imports carry the same keywords and alternate artwork into both modes, with the dark wallpaper dim retained. An imported theme whose asset order was already reversed retains that order when the Lab reversal switch is off.

The screenshot tests `pullDown` and `lab` capture the launcher panel and individual Lab settings. Set `KMEEXT_WECHAT_MIKU_THEME` to a converted copy of the source sample to share it across the baseline and updated captures. The profile blur test uses the sample's main wallpaper in the profile slot to exercise the Other setting.
