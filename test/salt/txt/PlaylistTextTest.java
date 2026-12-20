package salt.txt;

import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;

import static java.nio.charset.StandardCharsets.*;
import static salt.txt.PlaylistText.*;

/** 仅使用临时 TXT 和虚拟曲库。运行平台与目标播放器相同（Windows）。 */
public final class PlaylistTextTest {
    private static int checks;
    private static final List<Track> LIBRARY = List.of(
            new Track("1", "D:/Music/甲/现场/同名.mp3"),
            new Track("2", "D:/Music/乙/现场/同名.mp3"),
            new Track("3", "E:/Music/乙/现场/同名.mp3"),
            new Track("4", "D:/Music/甲/4 + 5.flac"),
            new Track("5", "D:/Music/乙/序曲.ogg"),
            new Track("6", "D:/Music/乙/Café.mp3"),
            new Track("7", "D:/Music/乙/CUE.flac"),
            new Track("8", "D:/Music/乙/CUE.flac"),
            new Track("9", "https://invalid.example/网络.mp3"),
            new Track("10", "\\\\server\\share\\网络.mp3"),
            new Track("11", "D:/Music/甲/Tune #1.ogg"),
            new Track("12", "D:/Music/甲/乐谱𝄞.ogg"),
            new Track("", "D:/Music/空ID.wav"),
            new Track("14", ""));

    public static void main(String[] args) throws Exception {
        Path txt = Files.createTempFile("playlist-text-", ".txt");
        selection(txt);
        names(txt);
        encodings(txt);
        exportCases(txt);
        System.out.println("PlaylistTextTest OK (" + checks + " checks)");
    }

    private static void names(Path txt) throws IOException {
        var library = List.of(
                new Track("path", "D:/Music/初夏.flac", "未寄出的信", "风铃"),
                new Track("title", "D:/Music/001.ogg", "初夏", "青苔"),
                new Track("east", "D:/Music/002.flac", "向阳", "东岸"),
                new Track("west", "D:/Music/003.mp3", "向阳", "西岸"),
                new Track("live", "D:/Music/004.flac", "向阳 (Live)", "东岸"),
                new Track("latin", "D:/Music/005.wav", "Blue Sky", "Ivy"),
                new Track("special", "D:/Music/006.ogg", "昼/夜: Where?", "山雀"),
                new Track("bare", "D:/Music/朔风 - 潮汐.ogg"),
                new Track("mix1", "D:/Music/007.flac", "远山", "旅人"),
                new Track("mix2", "D:/Music/008.mp3", "远山", "旅人"),
                new Track("remote", "https://invalid.example/009.mp3", "云端", "云"));

        // 同一个名称可能恰好是另一首歌的文件名。有明确路径时优先采用路径。
        Files.writeString(txt, """
                D:/Music/初夏.flac
                初夏
                /storage/emulated/0/Music/初夏.flac
                未寄出的信
                青苔 - 初夏
                """);
        var exact = read(txt, library);
        equal(List.of("path","title"), exact.ids());
        equal(java.util.Map.of("title","初夏"), exact.named());
        equal(3, exact.duplicates());
        equal(List.of(), exact.issues());

        Files.writeString(txt, """
                01. 东岸 - 《向阳》
                向阳 - 西岸
                东岸 - 向阳（Ｌｉｖｅ）
                ４、ＩＶＹ　－　bLUE   SKY
                昼/夜: Where?
                /storage/emulated/0/Music/朔风 - 潮汐.mp3
                """);
        var matched = read(txt, library);
        equal(List.of("east","west","live","latin","special","bare"), matched.ids());
        equal(List.of(), matched.issues());
        equal(0, matched.duplicates());
        equal("01. 东岸 - 《向阳》", matched.named().get("east"));
        equal("/storage/emulated/0/Music/朔风 - 潮汐.mp3", matched.named().get("bare"));

        Files.writeString(txt, """
                向阳
                旅人 - 远山
                西岸 - 初夏
                初夏 - 东岸
                东岸 - 向阳 (伴奏)
                https://invalid.example/初夏.flac
                云端
                潮汐
                朔风 - 潮汐
                潮汐 - 朔风
                """);
        var conflicts = read(txt, library);
        equal(List.of("bare"), conflicts.ids());
        equal(2, conflicts.duplicates());
        equal(List.of(1,2,3,4,5,6,7), conflicts.issues().stream().map(Issue::line).toList());
        equal(true, conflicts.issues().get(0).reason().contains("同名"));
        equal(true, conflicts.issues().get(1).reason().contains("同名"));
        equal(conflicts, read(txt, library.reversed()));

        // 多语言匹配（含韩文 NFD 分解 Jamo 匹配 NFC）。
        var multi = List.of(
                new Track("kr", "D:/Music/kr.flac", "밤편지", "아이유"),
                new Track("jp", "D:/Music/jp.mp3", "夜に駆ける", "YOASOBI"),
                new Track("th", "D:/Music/th.flac", "สวัสดี", "ศิลปิน"),
                new Track("ru", "D:/Music/ru.ogg", "Привет", "Мир"));
        Files.writeString(txt, "아이유 - 밤편지\nYOASOBI - 夜に駆ける\nสวัสดี\nМир - Привет\n");
        var multiResult = read(txt, multi);
        equal(List.of("kr", "jp", "th", "ru"), multiResult.ids());
        equal(List.of(), multiResult.issues());
        equal(0, multiResult.duplicates());

        // 关闭自动识别缺失歌曲：TXT 文件严格仅按路径/文件名匹配，不回退歌名也不产生建议。
        var strictLib = List.of(
                new Track("exact", "D:/Music/精确.flac", "精确", "甲"),
                new Track("fallback", "D:/Music/其他文件名.flac", "缺失歌名", "乙"));
        Files.writeString(txt, "/storage/emulated/0/Music/精确.flac\n缺失歌名\n乙 - 缺失歌名\n");
        var strictRes = read(txt, strictLib, false);
        equal(List.of("exact"), strictRes.ids());
        equal(List.of(), strictRes.suggestions());
        equal(List.of(2, 3), strictRes.issues().stream().map(Issue::line).toList());

        // 粘贴歌单关闭自动识别：仅精确匹配，不生成相似建议。
        var strictPaste = readText("缺失歌名\n甲 - 缺失歌名", strictLib, false);
        equal(List.of("fallback"), strictPaste.ids());
        equal(List.of(), strictPaste.suggestions());
        equal(List.of(2), strictPaste.issues().stream().map(Issue::line).toList());

        // 手动去除已自动识别曲目并记入跳过原因。
        var withAuto = read(txt, strictLib, true);
        equal(List.of("exact", "fallback"), withAuto.ids());
        var removed = removeMatched(withAuto, java.util.Set.of("fallback"));
        equal(List.of("exact"), removed.ids());
        equal(java.util.Map.of(), removed.named());
        equal(true, removed.issues().stream().anyMatch(i -> "已手动去除".equals(i.reason())));
    }

    private static void selection(Path txt) throws IOException {
        Files.writeString(txt, """
                /storage/emulated/0/Music/乙/序曲.OGG
                /storage/emulated/0/Music/甲/现场/同名.mp3
                /storage/emulated/0/Music/乙/现场/同名.mp3

                同名.mp3
                "e:\\MUSIC\\乙\\现场\\同名.mp3"
                file:///D:/Music/甲/4%20+%205.flac
                file:///storage/emulated/0/陌生目录/序曲.ogg
                ./现场/../序曲.ogg
                /storage/0/旧曲库/Cafe\u0301.mp3
                /storage/0/丢失.ogg
                D:/Music/乙/CUE.flac
                https://invalid.example/网络.mp3
                file://server/share/网络.mp3
                file:///D:/Music/甲/Tune%20%231.ogg
                file:///D:/Music/甲/%zz.ogg
                D:/Music/空ID.wav
                file:/D:/Music/甲/乐谱𝄞.ogg
                """);
        Result r = read(txt, LIBRARY);
        equal(List.of("5", "1", "3", "4", "6", "10", "11", "12"), r.ids());
        equal(2, r.duplicates());
        equal(List.of(3, 5, 11, 12, 13, 16, 17), r.issues().stream().map(Issue::line).toList());
        equal("/storage/emulated/0/Music/乙/现场/同名.mp3", r.issues().getFirst().text());
        equal(true, r.issues().getFirst().reason().contains("同名"));
        equal("UTF-8", r.encoding());

        Files.writeString(txt, "歌曲.mp3\r\n../另一个.mp3");
        List<Track> relative = List.of(
                new Track("a", "D:/歌曲.mp3"),
                new Track("b", txt.resolveSibling("歌曲.mp3").toString()),
                new Track("c", "D:/另一个.mp3"),
                new Track("d", txt.resolveSibling("../另一个.mp3").normalize().toString()));
        equal(List.of("b", "d"), read(txt, relative).ids());
        Files.writeString(txt, "\r\n  \n");
        equal(List.of(), read(txt, LIBRARY).ids());
        equal(List.of(), read(txt, LIBRARY).issues());
    }

    private static void encodings(Path txt) throws IOException {
        for (Charset cs : List.of(UTF_8, UTF_16LE, UTF_16BE, Charset.forName("GB18030"))) {
            String bom = cs.name().startsWith("UTF") ? "\uFEFF" : "";
            Files.writeString(txt, bom + "序曲.ogg\r\n4 + 5.flac\r乐谱𝄞.ogg", cs);
            Result r = read(txt, LIBRARY);
            equal(List.of("5", "4", "12"), r.ids());
            equal(cs.name(), r.encoding());
        }
        Files.write(txt, new byte[]{(byte) 0xff, (byte) 0xfe, 0x20});
        rejectedInput(txt);
        Files.write(txt, new byte[]{0, 1, 2, 3});
        rejectedInput(txt);
        Files.writeString(txt, "\n".repeat(200_001));
        rejectedInput(txt);
    }

    private static void exportCases(Path txt) throws IOException {
        List<String> paths = List.of("D:/Music/乙/序曲.ogg", "D:/Music/甲/4 + 5.flac");
        equal("D:\\Music", suggestRoot(paths));
        equal("D:\\Music\\乙", suggestRoot(List.of(paths.getFirst())));
        equal("", suggestRoot(List.of("D:/Music/a.ogg", "E:/Music/b.ogg")));
        equal("", suggestRoot(List.of()));
        equal("D:\\Music\\乙\\序曲.ogg\nD:\\Music\\甲\\4 + 5.flac", export(paths, "", ""));
        String android = export(paths, "d:\\music\\", "/storage/emulated/0/Music/");
        equal("/storage/emulated/0/Music/乙/序曲.ogg\n/storage/emulated/0/Music/甲/4 + 5.flac", android);
        Files.writeString(txt, android, UTF_8);
        equal(List.of("5", "4"), read(txt, LIBRARY).ids());
        equal("/Music/网络.mp3", export(List.of("file://server/share/网络.mp3"), "//server/share", "/Music"));
        rejected(() -> export(paths, "D:/Music/甲", "/Music"));
        rejected(() -> export(paths, "D:/Music", "../music"));
        rejected(() -> export(paths, "D:/Music", "/Music/../../other"));
        rejected(() -> export(paths, "D:/Music", "/Music\n/other"));
        rejected(() -> export(paths, "", "/Music"));
        equal("乙/序曲.ogg\n甲/4 + 5.flac", export(paths, "D:/Music", ""));
        equal("序曲.ogg", export(List.of("D:/Music/序曲.ogg"), "D:/Music", ""));
        rejected(() -> export(List.of("D:/Music/../outside.mp3"), "D:/Music", "/Music"));
        rejected(() -> export(List.of("D:/Music2/outside.mp3"), "D:/Music", "/Music"));
        rejected(() -> export(List.of("D:/Music/a.mp3", "d:/music/A.mp3"), "D:/Music", "/Music"));
        rejected(() -> export(List.of("D:/Music/a.mp3\nother.mp3"), "", ""));
        rejected(() -> export(List.of(), "", ""));

        // 仅歌名导出（无路径），兼容空路径曲目与多语言。
        var namedTracks = List.of(
                new Track("a", "", "밤편지", "아이유"),
                new Track("b", "D:/Music/jp.flac", "夜に駆ける", ""),
                new Track("c", "D:/Music/乙/序曲.ogg", "", ""),
                new Track("d", "D:/Music/th.mp3", "สวัสดี", "ศิลปิน"),
                new Track("e", "D:/Music/ru.ogg", "Привет", "Мир"));
        String namesOut = exportNames(namedTracks);
        equal("아이유 - 밤편지\n夜に駆ける\n序曲\nศิลปิน - สวัสดี\nМир - Привет", namesOut);
        Files.writeString(txt, namesOut, UTF_8);
        var back = read(txt, List.of(
                new Track("a", "D:/Music/kr.flac", "밤편지", "아이유"),
                new Track("b", "D:/Music/jp.flac", "夜に駆ける", ""),
                new Track("c", "D:/Music/乙/序曲.ogg", "", ""),
                new Track("d", "D:/Music/th.mp3", "สวัสดี", "ศิลปิน"),
                new Track("e", "D:/Music/ru.ogg", "Привет", "Мир")));
        equal(List.of("a", "b", "c", "d", "e"), back.ids());
        equal(List.of(), back.issues());
        rejected(() -> exportNames(List.of()));
        rejected(() -> exportNames(List.of(new Track("x", "", "", ""))));
    }

    private static void equal(Object expected, Object actual) {
        if (!Objects.equals(expected, actual))
            throw new AssertionError("expected " + expected + ", got " + actual);
        checks++;
    }

    private static void rejected(Runnable task) {
        try {
            task.run();
            throw new AssertionError("应拒绝导出");
        } catch (IllegalArgumentException ok) {
            checks++;
        }
    }

    private static void rejectedInput(Path txt) {
        try {
            read(txt, LIBRARY);
            throw new AssertionError("应拒绝导入");
        } catch (IOException ok) {
            checks++;
        }
    }
}
