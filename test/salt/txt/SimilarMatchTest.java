package salt.txt;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import java.util.*;
import java.util.List;
import java.util.stream.Stream;
import javax.imageio.ImageIO;
import javax.swing.*;

/** 测试相似歌曲候选检索、顺序合并、路径定位命令、多语言弹窗交互与深浅主题离屏渲染。 */
public final class SimilarMatchTest {
    private static int checks;

    private static void ok(boolean cond, String message) {
        if (!cond) throw new AssertionError(message);
        checks++;
    }

    private static void eq(Object expected, Object actual) {
        if (!Objects.equals(expected, actual)) throw new AssertionError(expected + " != " + actual);
        checks++;
    }

    private static Stream<Component> tree(Component c) {
        return c instanceof Container parent ? Stream.concat(Stream.of(c),
                Arrays.stream(parent.getComponents()).flatMap(SimilarMatchTest::tree)) : Stream.of(c);
    }

    private static JButton button(Component root, String title) {
        return tree(root).filter(c -> c instanceof JButton b && title.equals(b.getText()))
                .map(c -> (JButton) c).findFirst().orElseThrow(() -> new AssertionError("Missing button: " + title));
    }

    private static void matching() throws Exception {
        var library = List.of(
                new PlaylistText.Track("exact1", "D:/Music/晨光.flac", "晨光", "北岸"),
                new PlaylistText.Track("m_multi", "D:/Music/音乐1 -制作人1，2，3，4，5.flac", "音乐1", "制作人1，2，3，4，5"),
                new PlaylistText.Track("m_p2_left", "D:/Music/制作人2 - 音乐1.mp3", "音乐1", "制作人2"),
                new PlaylistText.Track("m_p2_bare", "D:/Music/音乐1 - 制作人2.ogg"),
                new PlaylistText.Track("m_live", "D:/Music/音乐1 (Live).flac", "音乐1 (Live)", "制作人1"),
                new PlaylistText.Track("kr_alt", "D:/Music/kr/밤편지 - Cover.mp3", "밤편지", "CoverArtist"),
                new PlaylistText.Track("jp_alt", "D:/Music/jp/夜に駆ける (Piano).flac", "夜に駆ける (Piano)", "Someone"),
                new PlaylistText.Track("th_alt", "D:/Music/th/สวัสดี.ogg", "สวัสดี", "Other"),
                new PlaylistText.Track("noise", "D:/Music/完全无关.mp3", "完全无关", "路人甲")
        );

        String txt = String.join("\n",
                "晨光",
                "音乐1 -  制作人1",
                "아이유 - 밤편지",
                "YOASOBI - 夜に駆ける",
                "ไม่ตรงเลย",
                "https://invalid.example/song.mp3",
                "完全不存在的一首歌"
        );
        var result = PlaylistText.readText(txt, library);
        eq(List.of("exact1"), result.ids());
        eq(3, result.suggestions().size());

        // 第 2 行「音乐1 -  制作人1」：多制作人曲目排在最前，其次歌名相同歌手不同，再其次版本不同。
        var s0 = result.suggestions().get(0);
        eq(2, s0.line());
        eq("多制作人/合作歌手", s0.reason());
        eq("m_multi", s0.candidates().getFirst().id());
        var s0Ids = s0.candidates().stream().map(PlaylistText.Track::id).toList();
        ok(s0Ids.contains("m_p2_left"), "应包含制作人2-音乐1");
        ok(s0Ids.contains("m_p2_bare"), "应包含无标签音乐1-制作人2");
        ok(s0Ids.contains("m_live"), "应包含版本不同曲目");
        ok(!s0Ids.contains("noise"), "不应误报无关曲目");

        // 韩文与日文相似候选
        eq(3, result.suggestions().get(1).line());
        eq("kr_alt", result.suggestions().get(1).candidates().getFirst().id());
        eq(4, result.suggestions().get(2).line());
        eq("jp_alt", result.suggestions().get(2).candidates().getFirst().id());

        // 确认合并后按原始 TXT 行顺序保留，移除已解决的 issue 与 suggestion。
        var chosen = new LinkedHashMap<Integer, PlaylistText.Track>();
        chosen.put(4, s0.candidates().getFirst()); // 测试错序插入也按行号排序
        chosen.clear();
        chosen.put(4, result.suggestions().get(2).candidates().getFirst());
        chosen.put(2, s0.candidates().stream().filter(t -> t.id().equals("m_p2_left")).findFirst().orElseThrow());
        var merged = PlaylistText.applySuggestions(result, chosen);
        eq(List.of("exact1", "m_p2_left", "jp_alt"), merged.ids());
        eq(1, merged.suggestions().size());
        eq(3, merged.suggestions().getFirst().line());
        ok(merged.issues().stream().noneMatch(i -> i.line() == 2 || i.line() == 4), "已同意行应移出未匹配列表");
        eq("音乐1 -  制作人1", merged.named().get("m_p2_left"));

        // 无标签纯文件「制作人1 - 音乐1」与空格/连字符不规范的情况。
        var bareLib = List.of(new PlaylistText.Track("b1", "D:/Music/制作人1 - 音乐1.mp3"));
        var bareRes = PlaylistText.readText("音乐1 -  制作人1", bareLib);
        eq(List.of("b1"), bareRes.ids());
        eq(List.of(), bareRes.suggestions());

        // 已有歌单过滤：已在歌单中的相似候选不应重复弹窗。
        Map<String, String> allPaths = new HashMap<>();
        for (var t : library) allPaths.put(t.id(), t.path());
        var filtered = Transfer.filter(result, allPaths, Set.of("kr_alt"));
        eq(2, filtered.result().suggestions().size());
        ok(filtered.result().suggestions().stream().noneMatch(s -> s.line() == 3), "已在歌单的候选应被过滤");
        var applied = Transfer.applySuggestions(filtered, Map.of(2, s0.candidates().getFirst()));
        eq(List.of("exact1", "m_multi"), applied.result().ids());
        eq(List.of("D:/Music/晨光.flac", "D:/Music/音乐1 -制作人1，2，3，4，5.flac"), applied.paths());
        eq(1, applied.result().suggestions().size());

        // 定位命令（含空格和逗号路径）
        Path dir = Files.createTempDirectory("salt reveal,test");
        Path song = Files.writeString(dir.resolve("track, 01.mp3"), "x");
        var cmd = SimilarDialog.buildRevealCommand(song);
        eq("explorer.exe", cmd.get(0));
        eq("/select," + song.toAbsolutePath().normalize(), cmd.get(1));

        // 路径型 TXT 条目主行显示文件名，目录放次行；纯歌名（含带斜杠歌名）原样保留。
        eq("China-E - 徐梦圆.mp3", SimilarDialog.formatQueryTitle("/storage/emulated/0/Music/China-E - 徐梦圆.mp3"));
        eq("/storage/emulated/0/Music", SimilarDialog.formatQueryDir("/storage/emulated/0/Music/China-E - 徐梦圆.mp3"));
        eq("歌名.flac", SimilarDialog.formatQueryTitle("D:\\Music\\子目录\\歌名.flac"));
        eq("D:\\Music\\子目录", SimilarDialog.formatQueryDir("D:\\Music\\子目录\\歌名.flac"));
        eq("AC/DC - 晴天?", SimilarDialog.formatQueryTitle("AC/DC - 晴天?"));
        eq("", SimilarDialog.formatQueryDir("AC/DC - 晴天?"));
        eq("音乐1 -  制作人1", SimilarDialog.formatQueryTitle("音乐1 -  制作人1"));
        eq("", SimilarDialog.formatQueryDir("音乐1 -  制作人1"));

        // 悬停提示文案包含完整文件名与完整路径
        String qTip = SimilarDialog.queryTooltip("/storage/emulated/0/Music/China-E - 徐梦圆.mp3");
        eq("China-E - 徐梦圆.mp3\n/storage/emulated/0/Music/China-E - 徐梦圆.mp3", qTip);
        eq("AC/DC - 晴天?", SimilarDialog.queryTooltip("AC/DC - 晴天?"));
        String tTip = SimilarDialog.trackTooltip(new PlaylistText.Track(
                "x", "D:/Music/Long/China-E - 徐梦圆 (Extended).flac", "China-E (Extended)", "徐梦圆"));
        ok(tTip.contains("徐梦圆 - China-E (Extended)"), "悬停应含完整曲目名: " + tTip);
        ok(tTip.contains("China-E - 徐梦圆 (Extended).flac"), "悬停应含完整文件名: " + tTip);
        ok(tTip.contains("D:/Music/Long/China-E - 徐梦圆 (Extended).flac"), "悬停应含完整路径: " + tTip);
    }

    private static void renderDialog(SimilarDialog dlg, String name) {
        if (!dlg.isDisplayable()) dlg.addNotify();
        dlg.validate();
        String out = System.getProperty("preview.dir");
        var panel = dlg.getContentPane();
        var img = new BufferedImage(panel.getWidth(), panel.getHeight(), BufferedImage.TYPE_INT_RGB);
        var g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        try { panel.printAll(g); }
        finally { g.dispose(); }
        if (out != null) {
            try { ImageIO.write(img, "png", Path.of(out, name + ".png").toFile()); }
            catch (Exception e) { throw new AssertionError(e); }
        }
    }

    private static void dialog() throws Exception {
        var suggestions = List.of(
                new PlaylistText.Suggestion(54, "/storage/emulated/0/Music/China-E - 徐梦圆.mp3", "多制作人/合作歌手", List.of(
                        new PlaylistText.Track("c1", "D:/Music/China-E - 徐梦圆.flac", "China-E", "徐梦圆"),
                        new PlaylistText.Track("c2", "D:/Music/徐梦圆 - China-E (Remix).flac", "China-E (Remix)", "徐梦圆"))),
                new PlaylistText.Suggestion(2, "音乐1 -  制作人1", "多制作人/合作歌手", List.of(
                        new PlaylistText.Track("m1", "D:/Music/音乐1 -制作人1，2，3，4，5.flac", "音乐1", "制作人1，2，3，4，5"),
                        new PlaylistText.Track("m2", "D:/Music/制作人2 - 音乐1.mp3", "音乐1", "制作人2"),
                        new PlaylistText.Track("m3", "D:/Music/音乐1 (Live).flac", "音乐1 (Live)", "制作人1"))),
                new PlaylistText.Suggestion(3, "아이유 - 밤편지", "歌名相同，歌手不同", List.of(
                        new PlaylistText.Track("k1", "D:/Music/kr/밤편지 - Cover.mp3", "밤편지", "CoverArtist"))),
                new PlaylistText.Suggestion(4, "YOASOBI - 夜に駆ける", "版本信息不同", List.of(
                        new PlaylistText.Track("j1", "D:/Music/jp/夜に駆ける (Piano).flac", "夜に駆ける (Piano)", "Someone")))
        );

        var dark = SaltAppearance.current();
        var light = new SaltAppearance(new Color(0xF3F3F3), Color.WHITE, new Color(0xFAFAFA),
                new Color(0xD8D8D8), new Color(0x202020), new Color(0x606060), new Color(0x0067C0),
                Color.WHITE, new Color(0xEAEAEA), new Color(0xDDDDDD), new Color(0xD9EDFF), 12, false);

        var dlg = new SimilarDialog(null, suggestions);
        try {
            // 校验表头三列存在
            ok(tree(dlg).anyMatch(c -> c instanceof JLabel l && "TXT 歌曲".equals(l.getText())), "缺少表头 TXT 歌曲");
            ok(tree(dlg).anyMatch(c -> c instanceof JLabel l && "识别到的歌曲".equals(l.getText())), "缺少表头 识别到的歌曲");
            ok(tree(dlg).anyMatch(c -> c instanceof JLabel l && "操作".equals(l.getText())), "缺少表头 操作");

            // 默认全部不同意
            eq(0, dlg.selectedChoices().size());
            eq("全部跳过并继续", button(dlg, "全部跳过并继续").getText());

            // 全部同意
            button(dlg, "全部同意").doClick(0);
            eq(4, dlg.selectedChoices().size());
            eq("c1", dlg.selectedChoices().get(54).id());
            eq("确认使用（4 首）", button(dlg, "确认使用（4 首）").getText());
            dlg.updateTheme();
            renderDialog(dlg, "similar-dark");

            // 全部不同意 -> 再切换多候选（自动勾选同意）
            button(dlg, "全部不同意").doClick(0);
            eq(0, dlg.selectedChoices().size());
            dlg.selectCandidate(0, 1);
            eq(1, dlg.selectedChoices().size());
            eq("c2", dlg.selectedChoices().get(54).id());
            dlg.setAccepted(2, true);

            // 切换浅色主题验证同步刷新
            SaltAppearance.apply(light);
            dlg.updateTheme();
            renderDialog(dlg, "similar-light");
            eq(2, dlg.selectedChoices().size());
        } finally {
            dlg.dispose();
            SaltAppearance.apply(dark);
        }
    }

    public static void main(String[] args) throws Exception {
        matching();
        SwingUtilities.invokeAndWait(() -> {
            try { dialog(); }
            catch (Exception e) { throw new RuntimeException(e); }
        });
        System.out.println("SimilarMatchTest OK (" + checks + " checks)");
    }
}
