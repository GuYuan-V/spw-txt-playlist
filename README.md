# TXT 歌单导入导出 1.0.4

适用于 Windows 上的 Salt Player 1.20.0，开发和离线验证使用 Steam 版。无需另装 Java 即可在播放器里使用。

## 界面预览

| 粘贴歌名导入 | 预览匹配结果 |
| --- | --- |
| ![粘贴歌名导入](previews/showcase/01-paste.png) | ![预览匹配结果](previews/showcase/02-match.png) |
| **已有歌单追加与右键菜单** | **导出手机端 TXT** |
| ![已有歌单追加与右键菜单](previews/showcase/03-append.png) | ![导出手机端 TXT](previews/showcase/04-export.png) |

![跟随播放器深浅外观](previews/showcase/05-theme.png)

## 安装和操作

在 **模组管理 → 导入模组** 选择从 [GitHub Releases](https://github.com/GuYuan-V/spw-txt-playlist/releases/latest) 下载的 `plugin-local.salt.txtplaylist-1.0.4.spmod`，在模组的操作菜单中启用。若已通过 Steam 创意工坊订阅本模组，请勿同时保留本地导入的同 ID（`local.salt.txtplaylist`）版本，否则播放器会将两份同时停用。更新后播放器可能停用模组。请打开开关，核对权限并自行确认“信任并启用”。读取曲库用于匹配和导出，写入曲库用于新建和添加歌曲，界面 Hook 提供侧栏右键操作，快捷键权限仅用于应用内快捷键。修改授权时先停用再启用。参见[官方安装说明](https://saltplayer.com/workshop/usage)。

| 操作 | 入口 |
| --- | --- |
| 导入为新歌单 | 右键侧栏“新建歌单” → “导入歌单”，也可按 Ctrl+Alt+I |
| 普通新建 | 左键“新建歌单”，或右键后选“新建歌单” |
| 添加到已有歌单 | 右键目标歌单，选择“从 TXT 添加歌曲” |
| 导出 | 右键目标歌单，选择“导出 TXT”，或按 Ctrl+Alt+E 选择歌单 |

三个操作也可通过 **模组管理 → TXT 歌单导入导出 → 配置** 打开。通过右键进入时自动选中目标歌单。右键菜单未出现时，请核对模组启用状态及“允许修改应用行为与界面”权限。

导入和追加都支持打开 TXT、拖入 TXT 或直接粘贴歌名。已有歌单菜单保留“编辑”和“删除”，两个 TXT 操作显示在“删除”上方。文件选择使用播放器内置的 Windows 文件对话框。

## 跟随播放器外观

右键“新建歌单”和已有歌单均由播放器绘制菜单。1.0.4 在新建项处调用播放器原生的 `PopupActionMenu`，继承当前界面的配色、字体、圆角、悬停和模糊效果。

导入、导出窗口读取当前 SaltTheme 配色、强调色与圆角。更换主题时会更新已经打开的窗口，保留当前输入和匹配预览。

纯色、云母、云母 Alt、亚克力会根据播放器选择向 Windows 请求相应效果。实际透明度和材质取决于系统支持，无法启用材质时保留主题配色。播放器使用自定义壁纸时，模组窗口透出底下的背景，不读取壁纸文件。窗口里的模糊程度可能与播放器不同。

离屏预览使用模拟数据，可查看[已有歌单菜单](previews/menu-page.png)、[浅色新建菜单](previews/import-scene-100-first.png)、[深色新建菜单](previews/import-scene-150-first.png)、[浅色导入](previews/theme-import-light.png)、[粘贴歌单](previews/paste.png)、[匹配预览](previews/paste-preview.png)、[深色导出](previews/theme-export-dark.png)和[自定义强调色](previews/theme-export-custom.png)。

为排查右键异常，模组在本机 `%LOCALAPPDATA%\SaltTxtPlaylist\activity.log` 记录启动、方法注册、菜单显示、主题读取和异常的简要状态，不写入歌曲信息和所选路径。

## 按歌名或路径导入

1. 在播放器里扫描本地音乐目录。匹配只查已入库的本地歌曲，不会联网搜索、下载或自动收录文件。
2. 右键“新建歌单”选“导入歌单”，或在已有歌单上选“从 TXT 添加歌曲”。进入“粘贴歌单”，每行输入一首。也可以在“TXT 文件”页拖入文件、选择文件或粘贴 TXT 的位置。两种输入都允许混用下面的格式。

   ```text
   晚风
   北岸 - 潮汐
   晴天 - 星空
   04. 光年 - 晚风 (Live)
   月光.flac
   /storage/emulated/0/Music/海浪.mp3
   ```

3. 点“预览匹配结果”，核对原文对应的本地文件。纯歌名、`歌手 - 歌名`、`歌名 - 歌手` 都可以。遇到同名歌曲，请补充歌手，或用更完整的文件名、路径区分。未匹配和无法区分的条目会跳过，原文可另存为 TXT。
4. 核对名称后，点击“新建歌单”或“添加歌曲”才写入。新建会拒绝重名。添加仅支持本地歌单，会跳过已有歌曲，保留排序设置。按加入时间倒序时，新歌在前。

有路径时优先按完整路径、末尾目录层级和唯一文件名匹配。找不到同名文件时，再按歌曲标签和去掉扩展名的文件名匹配。匹配时会处理常见序号、大小写、全半角和空格差异，保留 Live、伴奏等版本信息。文件名相同的不同录音仍可能混淆，请以预览为准。

支持 UTF-8、带 BOM 的 UTF-16、GB18030 回退、LF 或 CRLF。可识别 Windows 路径、安卓路径、file URI 和相对 TXT 所在位置的路径。空行忽略，按首次出现顺序去重。单次上限为 16 MiB、20 万行。

## 导出到手机

默认写入 UTF-8，无 BOM，行间 LF，末尾无换行。歌单名用作建议文件名。只新建文件，不覆盖已有文件。

例如电脑文件位于 `D:\Music\歌手\歌曲.flac`，手机上对应文件位于 `/storage/emulated/0/Music/歌手/歌曲.flac`。将电脑音乐目录设为 `D:\Music`，手机对应目录设为 `/storage/emulated/0/Music`。核对路径预览，另存后将 TXT 传到手机导入。

手机模式使用一对目录，目录下的子目录、文件名和大小写应与手机一致。跨盘或没有统一根目录的歌单，可选“保留电脑原路径”导出。缺少本地路径、映射越界、多个曲目共用同一音频路径时，会中止导出并提示原因。

## 开发与验证

- 使用 JDK 25 和 PowerShell 7，在项目根执行 `./build.ps1 -Player '播放器安装目录' -Jdk 'JDK 25 目录'`，也可通过环境变量 `SPW_DIR` / `JAVA_HOME` 传入路径。构建使用本机播放器自带的 JVM 类作为编译依赖，成品只含本项目类、清单和配置。
- 可选参数 `-Samples @('65.txt','133.txt')` 使用原始手机 TXT 验证往返，`-Render` 在临时目录生成离屏窗口预览。无网络依赖。测试使用模拟曲库和独立的 Room 内存库。
- [Workshop API](https://github.com/Moriafly/spw-workshop-api) 用于生命周期、权限、曲库读取、快捷键和 Hook。公开 API 尚无歌单写入方法。`Playlists.java` 调用宿主已有歌单事务，`Sidebar.java` 适配侧栏，`ImportMenu.java` 接入宿主菜单和当前 Compose 场景，`SongIndex.java` 建立本地曲名和文件名索引。新版本可能改变内部接口，需要重新验证。插件不会自行打开真实数据库文件。
- 对照[按文件导入歌单](https://steamcommunity.com/sharedfiles/filedetails/?id=3824476448)的预览与添加流程。安卓原始格式样本来自 [#878](https://github.com/Moriafly/SaltPlayerSource/issues/878) 和 [#1402](https://github.com/Moriafly/SaltPlayerSource/issues/1402)。未附带参考 Mod、宿主代码或样本。
- 在 1.20.0 的深色和浅色主题下均已实际打开新建菜单及导入窗口。粘贴歌名后已验证新建和追加预览、跳过原因、去重及取消。未向实际歌单写入数据。
- 已验证 1.20.0 的 Hook 目标解析、侧栏回调、纯歌名与歌手组合匹配、文字和文件预览一致性、歌单事务与回滚、手机样本逐字节往返、原生菜单整页渲染与点击、主题切换后保留输入、PF4J 成品加载及模拟 API 启停。自动测试使用独立的内存曲库，不会向你的歌单写入数据。尚未在安卓真机上验证导入。

## 开源协议

本项目基于 [MIT License](LICENSE) 开源。
