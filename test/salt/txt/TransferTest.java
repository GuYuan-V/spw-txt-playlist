package salt.txt;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import java.util.List;
import java.util.*;
import java.util.stream.Stream;
import javax.imageio.ImageIO;
import javax.swing.*;

public final class TransferTest {
    private static int checks;
    private static void eq(Object expected, Object actual) {
        if (!Objects.equals(expected, actual)) throw new AssertionError(expected + " != " + actual);
        checks++;
    }
    private static Stream<Component> tree(Component c) {
        return c instanceof Container parent ? Stream.concat(Stream.of(c),
                Arrays.stream(parent.getComponents()).flatMap(TransferTest::tree)) : Stream.of(c);
    }
    private static Stream<SaltControls.TextArea> textAreas(Component c) {
        return tree(c).filter(SaltControls.TextArea.class::isInstance)
                .filter(a -> SwingUtilities.getAncestorOfClass(SaltControls.Field.class, a) == null)
                .map(SaltControls.TextArea.class::cast);
    }
    private static JButton button(TransferWindow win, String title) {
        return tree(win).filter(c -> c instanceof JButton b && title.equals(b.getText()))
                .map(c -> (JButton)c).findFirst().orElseThrow();
    }
    private static BufferedImage render(TransferWindow dialog, String name) {
        if (!dialog.isDisplayable()) dialog.addNotify();
        dialog.validate();
        String out = System.getProperty("preview.dir");
        var panel = dialog.getContentPane();
        BufferedImage original = null;
        for (int percent : out == null ? new int[]{100} : new int[]{100,125,150}) {
            double scale = percent / 100.0;
            var img = new BufferedImage((int)Math.ceil(panel.getWidth()*scale),
                    (int)Math.ceil(panel.getHeight()*scale), BufferedImage.TYPE_INT_RGB);
            var g = img.createGraphics();
            g.scale(scale,scale);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            try { panel.printAll(g); }
            finally { g.dispose(); }
            if (percent == 100) original = img;
            if (out == null) continue;
            var file = name + (percent == 100 ? "" : "-" + percent) + ".png";
            try { ImageIO.write(img, "png", Path.of(out, file).toFile()); }
            catch (Exception e) { throw new AssertionError(e); }
        }
        return original;
    }

    private static void checkPaint(TransferWindow win, SaltAppearance theme, String name) {
        var image = render(win, name);
        // 居中取窗口左边距和主按钮内侧的纯色区域，避开文字、圆角和边框。
        eq(theme.background(), new Color(image.getRGB(8, image.getHeight()/2)));
        var action = win.getRootPane().getDefaultButton();
        eq(true, action.isEnabled());
        var point = SwingUtilities.convertPoint(action, 12, action.getHeight()/2, win.getContentPane());
        eq(theme.accent(), new Color(image.getRGB(point.x, point.y)));
    }

    private static void themes() {
        var dark = SaltAppearance.current();
        var light = new SaltAppearance(new Color(0xF3F3F3), Color.WHITE, new Color(0xFAFAFA),
                new Color(0xD8D8D8), new Color(0x202020), new Color(0x606060), new Color(0x0067C0),
                Color.WHITE, new Color(0xEAEAEA), new Color(0xDDDDDD), new Color(0xD9EDFF), 12, false);
        var custom = new SaltAppearance(light.background(), light.card(), light.field(), light.line(),
                light.ink(), light.muted(), new Color(0x8635B5), Color.WHITE, light.hover(), light.pressed(),
                new Color(0xF0DDFB), light.radius(), false);
        var win = new TransferWindow(() -> true);
        var exp = new TransferWindow(() -> true);
        try {
            win.showImport(null);
            exp.showExport("通勤收藏", List.of("D:\\Music\\精选\\遥远的歌.mp3"));
            win.addNotify();
            exp.addNotify();
            String file = "D:/Music/通勤收藏.txt";
            String root = "/storage/1234-5678/我的音乐";
            var path = tree(win).filter(SaltControls.Field.class::isInstance).map(SaltControls.Field.class::cast)
                    .findFirst().orElseThrow();
            path.setText(file);
            var target = tree(exp).filter(SaltControls.Field.class::isInstance).map(SaltControls.Field.class::cast)
                    .filter(f -> f.getText().equals("/storage/emulated/0/Music")).findFirst().orElseThrow();
            target.setText(root);
            // 保持两个窗口同时打开，依次切换明暗、仅换强调色、再恢复深色。
            for (var theme : List.of(light, custom, dark)) {
                SaltAppearance.apply(theme);
                eq(theme, SaltAppearance.current());
                var name = theme == light ? "light" : theme == custom ? "custom" : "dark";
                checkPaint(win, theme, "theme-import-" + name);
                checkPaint(exp, theme, "theme-export-" + name);
                eq(true, SwingUtilities.isDescendingFrom(path, win));
                eq(file, path.getText());
                eq("预览匹配结果", win.getRootPane().getDefaultButton().getText());
                eq(true, SwingUtilities.isDescendingFrom(target, exp));
                eq(root, target.getText());
                eq(true, button(exp, "手机路径").isSelected());
                for (var field : List.of(path, target)) {
                    eq(theme.ink(), field.getForeground());
                    eq(theme.accent(), field.getCaretColor());
                    eq(theme.selected(), field.getSelectionColor());
                }
                var sample = textAreas(exp).findFirst().orElseThrow();
                eq(root + "/精选/遥远的歌.mp3", sample.getText());
                eq(theme.ink(), sample.getForeground());
                eq(theme.card(), sample.getBackground());
                button(win,"粘贴歌单").doClick(0);
                var draft = textAreas(win).findFirst().orElseThrow();
                if (theme == light) draft.setText("晨光\n青山 - 遥远的歌\n아이유 - 밤편지\nYOASOBI - 夜に駆ける\nสวัสดี");
                eq("晨光\n青山 - 遥远的歌\n아이유 - 밤편지\nYOASOBI - 夜に駆ける\nสวัสดี",draft.getText());
                eq(theme.ink(),draft.getForeground());
                eq(theme.card(),draft.getBackground());
                eq(theme.accent(),draft.getCaretColor());
                checkPaint(win,theme,"theme-paste-" + name);
                button(win,"TXT 文件").doClick(0);
            }
        } finally {
            exp.dispose();
            win.dispose();
            SaltAppearance.apply(dark);
        }
    }
    private static void paste() {
        var win = new TransferWindow(() -> true);
        try {
            for (boolean adding : List.of(false,true)) {
                win.showImport(adding ? new Playlists.ListInfo("a","周末歌单") : null);
                button(win,"粘贴歌单").doClick(0);
                var area = textAreas(win).findFirst().orElseThrow();
                eq(true,area.isEditable());
                eq("",area.getText());
                area.setText("   \n");
                eq(false,win.getRootPane().getDefaultButton().isEnabled());
                String songs = "晨光\n青山 - 遥远的歌\n아이유 - 밤편지";
                area.setText(songs);
                eq(true,button(win,"预览匹配结果").isEnabled());
                render(win,adding ? "paste-append" : "paste");
                win.showPreview(null,new Transfer.Preview(new PlaylistText.Result(
                        List.of("b","a"),List.of(),0,"粘贴",Map.of("a","青山 - 遥远的歌","b","晨光")),
                        List.of("D:/Music/晨光.flac","D:/Music/遥远的歌.mp3"),0));
                render(win,adding ? "paste-append-preview" : "paste-preview");
                var title = tree(win).filter(SaltControls.Field.class::isInstance).map(SaltControls.Field.class::cast)
                        .findFirst().orElseThrow();
                eq(adding ? "周末歌单" : "我的歌单",title.getText());
                eq(!adding,title.isEditable());
                eq(adding ? "添加歌曲" : "新建歌单",win.getRootPane().getDefaultButton().getText());
                tree(win).filter(JButton.class::isInstance).map(JButton.class::cast)
                        .filter(b -> "返回歌单输入".equals(b.getAccessibleContext().getAccessibleName()))
                        .findFirst().orElseThrow().doClick(0);
                eq(true,button(win,"粘贴歌单").isSelected());
                eq(true,SwingUtilities.isDescendingFrom(area,win));
                eq(songs,area.getText());
                eq(true,area.isEditable());
            }
        } finally { win.dispose(); }
    }
    private static void ui() {
        var paths = List.of("D:\\Music\\新专辑\\01 - 晨光.flac", "D:\\Music\\精选\\遥远的歌.mp3");
        var win = new TransferWindow(() -> true);
        try {
            win.showImport(null);
            render(win, "start");
            eq(true, win.isUndecorated());
            eq(true, tree(win).anyMatch(c -> c instanceof JPanel p && p.getTransferHandler()!=null));
            eq("选择文件",win.getRootPane().getDefaultButton().getText());
            var tipList = SaltControls.list(2, i -> i == 0
                    ? "1  超长歌曲名称示例 - 制作人.flac"
                    : "2  아이유 - 밤편지 (Very Long Version).mp3", false);
            tipList.setSize(400, 100);
            eq(SaltControls.ScriptToolTip.class, tipList.createToolTip().getClass());
            var hoverFirst = new java.awt.event.MouseEvent(tipList, java.awt.event.MouseEvent.MOUSE_MOVED,
                    0, 0, 20, 12, 0, false);
            eq("1  超长歌曲名称示例 - 制作人.flac", tipList.getToolTipText(hoverFirst));
            var hoverMiss = new java.awt.event.MouseEvent(tipList, java.awt.event.MouseEvent.MOUSE_MOVED,
                    0, 0, 20, 95, 0, false);
            eq(null, tipList.getToolTipText(hoverMiss));
            var path = (SaltControls.Field)tree(win).filter(c -> c instanceof SaltControls.Field).findFirst().orElseThrow();
            path.setText("D:/Music/通勤收藏.txt");
            eq("预览匹配结果",win.getRootPane().getDefaultButton().getText());
            eq(Path.of("D:/Music/通勤收藏.txt"),TransferWindow.txtPath("\"D:/Music/通勤收藏.txt\""));
            try { TransferWindow.txtPath("D:/Music/1.mp3"); throw new AssertionError(); }
            catch (IllegalArgumentException expected) { checks++; }
            eq(button(win,"取消").getWidth(), button(win,"预览匹配结果").getWidth());
            win.showPreview(Path.of("通勤收藏.txt"), new Transfer.Preview(
                    new PlaylistText.Result(List.of("B","A"),
                            List.of(new PlaylistText.Issue(2, "/sdcard/other.mp3","未找到")),1,"UTF-8"),paths,0));
            render(win, "import");
            eq(true, button(win,"将要加入").isSelected());
            button(win,"跳过原因").doClick();
            eq(true, button(win,"跳过原因").isSelected());
            render(win, "skip");
            eq(true, win.getRootPane().getDefaultButton().isEnabled());
            win.showImport(new Playlists.ListInfo("list","周末歌单"));
            win.showPreview(Path.of("收藏.txt"), new Transfer.Preview(
                    new PlaylistText.Result(List.of("B","A"), List.of(),0,"UTF-8"),paths,2));
            render(win,"append");
            eq("添加歌曲",win.getRootPane().getDefaultButton().getText());
            // 自动识别缺失歌曲核对与去除测试（含离屏预览图 preview-auto.png）
            var autoResult = new PlaylistText.Result(
                    List.of("EX", "A1", "A2"),
                    List.of(new PlaylistText.Issue(4, "不存在.mp3", "本地曲库未匹配到歌曲")),
                    0, "UTF-8",
                    Map.of("A1", "/storage/emulated/0/Music/China-E - 徐梦圆.mp3", "A2", "아이유 - 밤편지"),
                    List.of(),
                    Map.of("EX", 1, "A1", 2, "A2", 3));
            var autoPreview = new Transfer.Preview(
                    autoResult,
                    List.of("D:/Music/精确.flac", "D:/Music/China-E - 徐梦圆.flac", "D:/Music/kr/밤편지.mp3"),
                    0,
                    Map.of("EX", "D:/Music/精确.flac", "A1", "D:/Music/China-E - 徐梦圆.flac", "A2", "D:/Music/kr/밤편지.mp3"),
                    Set.of(),
                    Map.of(
                            "EX", new PlaylistText.Track("EX", "D:/Music/精确.flac", "精确", "甲"),
                            "A1", new PlaylistText.Track("A1", "D:/Music/China-E - 徐梦圆.flac", "China-E", "徐梦圆"),
                            "A2", new PlaylistText.Track("A2", "D:/Music/kr/밤편지.mp3", "밤편지", "아이유")));
            win.showImport(null);
            var autoToggle = tree(win).filter(SaltControls.CheckBox.class::isInstance)
                    .map(SaltControls.CheckBox.class::cast).findFirst().orElseThrow();
            eq("自动识别缺失歌曲", autoToggle.getText());
            eq(true, autoToggle.isSelected());
            autoToggle.doClick(0);
            eq(false, autoToggle.isSelected());
            win.showPreview(Path.of("混杂.txt"), autoPreview);
            button(win, "自动识别（2）").doClick(0);
            render(win, "preview-auto");
            // 单条去除
            button(win, "去除").doClick(0);
            eq(true, button(win, "自动识别（1）").isVisible());
            // 一键去除全部剩余自动识别
            button(win, "去除全部自动识别（1）").doClick(0);
            eq(false, tree(win).anyMatch(c -> c instanceof JButton b && b.getText().startsWith("自动识别")));
            eq(true, win.getRootPane().getDefaultButton().isEnabled());
            win.showPreview(Path.of("空.txt"), new Transfer.Preview(
                    new PlaylistText.Result(List.of(), List.of(), 0, "UTF-8"), List.of(),0));
            eq(false, win.getRootPane().getDefaultButton().isEnabled());
        } finally { win.dispose(); }
        var exp = new TransferWindow(() -> true);
        try {
            exp.select(List.of(new Playlists.ListInfo("a","通勤收藏"), new Playlists.ListInfo("b","周末歌单")),null);
            render(exp,"select");
            exp.showExportTracks("通勤收藏", List.of(
                    new PlaylistText.Track("1", "D:\\Music\\新专辑\\01 - 晨光.flac", "晨光", "新专辑"),
                    new PlaylistText.Track("2", "D:\\Music\\精选\\遥远的歌.mp3", "遥远的歌", "青山")));
            render(exp, "export");
            var area = textAreas(exp).findFirst().orElseThrow();
            eq("/storage/emulated/0/Music/新专辑/01 - 晨光.flac\n/storage/emulated/0/Music/精选/遥远的歌.mp3", area.getText());
            var fields = tree(exp).filter(SaltControls.Field.class::isInstance).map(SaltControls.Field.class::cast).toList();
            var source = fields.get(0);
            var target = fields.get(1);
            // 手机对应目录留空 -> 导出相对路径
            target.setText("");
            eq(true, exp.getRootPane().getDefaultButton().isEnabled());
            eq("新专辑/01 - 晨光.flac\n精选/遥远的歌.mp3", area.getText());
            source.setText("X:/Other");
            eq(false, exp.getRootPane().getDefaultButton().isEnabled());
            button(exp,"电脑原路径").doClick();
            render(exp, "windows");
            eq(true, exp.getRootPane().getDefaultButton().isEnabled());
            eq(String.join("\n", paths), area.getText());
            button(exp,"仅歌名").doClick();
            render(exp, "names");
            eq(true, exp.getRootPane().getDefaultButton().isEnabled());
            eq("新专辑 - 晨光\n青山 - 遥远的歌", area.getText());
            // 含空路径曲目的歌单 -> 自动默认「仅歌名」且可导出，切回路径模式给出提示并禁用按钮
            exp.showExportTracks("跨平台歌单", List.of(
                    new PlaylistText.Track("k1", "", "밤편지", "아이유"),
                    new PlaylistText.Track("k2", "D:\\Music\\精选\\遥远的歌.mp3", "遥远的歌", "青山")));
            eq(true, button(exp,"仅歌名").isSelected());
            eq(true, exp.getRootPane().getDefaultButton().isEnabled());
            var emptyArea = textAreas(exp).findFirst().orElseThrow();
            eq("아이유 - 밤편지\n青山 - 遥远的歌", emptyArea.getText());
            button(exp,"手机路径").doClick();
            eq(false, exp.getRootPane().getDefaultButton().isEnabled());
            exp.done("已导出 TXT 歌单","D:/Music/通勤收藏.txt",paths.size());
            render(exp,"done");
            eq("完成",exp.getRootPane().getDefaultButton().getText());
            eq(true,button(exp,"完成").getWidth()>400);
        } finally { exp.dispose(); }
    }

    public static void main(String[] args) throws Exception {
        var filtered = Transfer.filter(new PlaylistText.Result(List.of("b","c","a"),List.of(),1,"UTF-8"),
                Map.of("a","one","b","two","c","three"),Set.of("c"));
        eq(List.of("b","a"),filtered.result().ids());
        eq(1,filtered.existing());
        eq(List.of("two","one"),filtered.paths());
        eq("_CON.txt",TransferWindow.fileName("CON"));
        eq("D:\\Music",TransferWindow.musicRoot(List.of("D:/Music/歌手/专辑/单曲.flac")));
        eq("A_B_.txt",TransferWindow.fileName("A/B* "));
        eq("歌单.txt",TransferWindow.fileName(".."));
        eq(List.of("two","one"),Transfer.orderedPaths(List.of("b","a"),Map.of("a","one","b","two")));
        try { Transfer.orderedPaths(List.of("a"),Map.of()); throw new AssertionError(); }
        catch (IllegalArgumentException expected) { checks++; }
        var out = Files.createTempDirectory("salt-save-").resolve("新建.txt");
        Transfer.writeNew(out,"甲\n乙");
        eq(-1,Arrays.mismatch(Files.readAllBytes(out),"甲\n乙".getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        try { Transfer.writeNew(out,"changed"); throw new AssertionError(); }
        catch (java.io.IOException expected) { checks++; }
        eq("甲\n乙",Files.readString(out));
        try { new Transfer(() -> false).create("已停用",List.of("x")); throw new AssertionError(); }
        catch (IllegalStateException expected) { eq("模组已停用",expected.getMessage()); }
        SwingUtilities.invokeAndWait(TransferTest::ui);
        SwingUtilities.invokeAndWait(TransferTest::themes);
        SwingUtilities.invokeAndWait(TransferTest::paste);
        System.out.println("TransferTest OK (" + checks + " checks)");
    }
}
