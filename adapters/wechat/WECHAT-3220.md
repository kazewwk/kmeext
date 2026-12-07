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
