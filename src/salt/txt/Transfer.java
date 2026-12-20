package salt.txt;

import com.xuncorp.spw.workshop.api.*;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import static java.nio.charset.StandardCharsets.UTF_8;

final class Transfer {
    record Preview(PlaylistText.Result result, List<String> paths, int existing) {}

    private final BooleanSupplier active;
    Transfer(BooleanSupplier active) { this.active = active; }

    private void check(boolean writing) {
        if (!active.getAsBoolean()) throw new IllegalStateException("模组已停用");
        var manager = WorkshopApi.manager();
        if (!manager.isPermissionGranted(PluginPermission.LIBRARY_READ))
            throw new IllegalStateException("请在模组管理中允许读取曲库。");
        if (writing && !manager.isPermissionGranted(PluginPermission.LIBRARY_WRITE))
            throw new IllegalStateException("新建歌单需要在模组管理中允许写入曲库。");
    }

    private List<PlaylistText.Track> library() throws Exception {
        check(false);
        var tracks = WorkshopApi.library().getAllTracks().toCompletableFuture().get(60, TimeUnit.SECONDS);
        var result = new ArrayList<PlaylistText.Track>(tracks.size());
        for (var track : tracks) result.add(new PlaylistText.Track(track.getId(),track.getPath(),
                track.getTitle(),track.getArtist()));
        check(false);
        return result;
    }

    private static Map<String,String> pathsById(List<PlaylistText.Track> tracks) {
        Map<String,String> paths = new HashMap<>();
        for (var t : tracks) paths.put(t.id(),t.path());
        return paths;
    }

    Preview preview(Path file, Playlists.ListInfo target) throws Exception {
        var library = library();
        return preview(PlaylistText.read(file,library),library,target);
    }

    Preview previewText(String text, Playlists.ListInfo target) throws Exception {
        var library = library();
        return preview(PlaylistText.readText(text,library),library,target);
    }

    private Preview preview(PlaylistText.Result result, List<PlaylistText.Track> library, Playlists.ListInfo target)
            throws Exception {
        check(false);
        var existing = target == null ? Set.<String>of() : new HashSet<>(new Playlists().trackIds(target.id()));
        return filter(result, pathsById(library), existing);
    }

    static Preview filter(PlaylistText.Result result, Map<String, String> paths, Set<String> existing) {
        var ids = result.ids().stream().filter(id -> !existing.contains(id)).toList();
        var selected = new PlaylistText.Result(ids, result.issues(), result.duplicates(), result.encoding(), result.named());
        return new Preview(selected, orderedPaths(ids, paths), result.ids().size() - ids.size());
    }

    List<Playlists.ListInfo> lists() throws Exception {
        check(false);
        return new Playlists().all();
    }

    void create(String title, List<String> ids) throws Exception {
        check(true);
        new Playlists().create(title.strip(), ids, () -> check(true));
    }

    int add(Playlists.ListInfo target, List<String> ids) throws Exception {
        check(true);
        var db = new Playlists();
        if (!db.all().contains(target)) throw new IllegalStateException("目标歌单已变更，请重新选择。");
        return db.append(target.id(), ids, () -> check(true));
    }

    void saveIssues(Path dest, List<PlaylistText.Issue> issues) throws IOException {
        check(false);
        writeNew(dest, String.join("\n", issues.stream().map(PlaylistText.Issue::text).toList()));
    }

    List<String> paths(String id) throws Exception {
        check(false);
        var ids = new Playlists().trackIds(id);
        if (ids.isEmpty()) throw new IllegalArgumentException("歌单中没有可导出的本地歌曲。");
        return orderedPaths(ids, pathsById(library()));
    }

    static List<String> orderedPaths(List<String> ids, Map<String, String> paths) {
        int missing = 0;
        List<String> ordered = new ArrayList<>(ids.size());
        for (String id : ids) {
            String path = paths.get(id);
            if (path == null || path.isBlank()) missing++;
            else ordered.add(path);
        }
        if (missing != 0) throw new IllegalArgumentException("有 " + missing + " 首歌曲缺少本机路径，请检查曲库后再试。");
        return List.copyOf(ordered);
    }

    void save(Path destination, List<String> paths, String from, String to) throws IOException {
        String data = PlaylistText.export(paths, from, to);
        check(false);
        writeNew(destination, data);
    }

    static void writeNew(Path destination, String text) throws IOException {
        if (!destination.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".txt"))
            throw new IllegalArgumentException("请选择 TXT 文件名。");
        try {
            Files.writeString(destination, text, UTF_8, StandardOpenOption.CREATE_NEW);
        } catch (FileAlreadyExistsException e) {
            throw new IOException("目标文件已存在。请换一个文件名，原文件已保留。", e);
        }
    }
}
