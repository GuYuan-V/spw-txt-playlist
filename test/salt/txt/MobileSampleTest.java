package salt.txt;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

import static java.nio.charset.StandardCharsets.UTF_8;

/** 可选复测。命令行传入手机原版 TXT 路径，仅在内存里模拟对应的 Windows 曲库。 */
public final class MobileSampleTest {
    public static void main(String[] args) throws Exception {
        if (args.length == 0) {
            System.out.println("MobileSampleTest skipped (no sample paths supplied)");
            return;
        }
        for (String arg : args) test(Path.of(arg));
    }

    private static void test(Path sample) throws Exception {
        byte[] original = Files.readAllBytes(sample);
        List<String> lines = Files.readAllLines(sample, UTF_8);
        if (lines.isEmpty() || lines.stream().anyMatch(line -> !line.startsWith("/")))
            throw new AssertionError("需要非空、每行一条绝对路径的手机歌单");
        List<Path> files = lines.stream().map(Path::of).toList();
        Path root = files.getFirst().getParent();
        for (Path file : files) {
            while (!file.getParent().startsWith(root)) root = root.getParent();
        }
        String androidRoot = root.toString().replace('\\', '/');
        Path windowsRoot = Path.of("D:/Sample Library");
        Map<String, String> paths = new LinkedHashMap<>();
        List<PlaylistText.Track> library = new ArrayList<>();
        for (Path file : files) {
            String id = Integer.toString(paths.size());
            String path = windowsRoot.resolve(root.relativize(file)).toString();
            paths.put(id, path);
            library.add(new PlaylistText.Track(id, path));
        }

        // 打乱曲库顺序，确保导入依据 TXT 排序。
        Collections.reverse(library);
        PlaylistText.Result result = PlaylistText.read(sample, library);
        if (!result.ids().equals(List.copyOf(paths.keySet())) || !result.issues().isEmpty() || result.duplicates() != 0)
            throw new AssertionError("未完全匹配，匹配 " + result.ids().size() + "，异常 " + result.issues().size()
                    + "，重复 " + result.duplicates());
        List<String> ordered = result.ids().stream().map(paths::get).toList();
        String detected = PlaylistText.suggestRoot(ordered);
        if (!windowsRoot.equals(Path.of(detected))) throw new AssertionError("曲库根目录推断有误");
        String output = PlaylistText.export(ordered, detected, androidRoot);
        int diff = Arrays.mismatch(original, output.getBytes(UTF_8));
        if (diff >= 0) throw new AssertionError("导出与原文从字节 " + diff + " 开始不同");
        System.out.printf("%s OK %d/%d, %s, issues=0, duplicates=0, %d bytes identical, root=%s%n",
                sample.getFileName(), ordered.size(), files.size(), result.encoding(), original.length, androidRoot);
    }
}
