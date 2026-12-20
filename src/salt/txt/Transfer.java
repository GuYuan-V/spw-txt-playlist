package salt.txt;

import com.xuncorp.spw.workshop.api.*;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import static java.nio.charset.StandardCharsets.UTF_8;

final class Transfer {
    record Preview(PlaylistText.Result result, List<String> paths, int existing,
                   Map<String, String> allPaths, Set<String> existingIds,
                   Map<String, PlaylistText.Track> tracksById) {
        Preview(PlaylistText.Result result, List<String> paths, int existing) {
            this(result, paths, existing, Map.of(), Set.of(), Map.of());
        }
        Preview(PlaylistText.Result result, List<String> paths, int existing,
                Map<String, String> allPaths, Set<String> existingIds) {
            this(result, paths, existing, allPaths, existingIds, Map.of());
        }
    }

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
        return preview(file, target, true);
    }

    Preview preview(Path file, Playlists.ListInfo target, boolean autoRecognize) throws Exception {
        var library = library();
        return preview(PlaylistText.read(file, library, autoRecognize), library, target);
    }

    Preview previewText(String text, Playlists.ListInfo target) throws Exception {
        return previewText(text, target, true);
    }

    Preview previewText(String text, Playlists.ListInfo target, boolean autoRecognize) throws Exception {
        var library = library();
        return preview(PlaylistText.readText(text, library, autoRecognize), library, target);
    }

    private Preview preview(PlaylistText.Result result, List<PlaylistText.Track> library, Playlists.ListInfo target)
            throws Exception {
        check(false);
        var existing = target == null ? Set.<String>of() : new HashSet<>(new Playlists().trackIds(target.id()));
        Map<String, PlaylistText.Track> byId = new HashMap<>(library.size());
        for (var t : library) {
            if (t.id() != null && !t.id().isBlank()) byId.put(t.id(), t);
        }
        var filtered = filter(result, pathsById(library), existing);
        return new Preview(filtered.result(), filtered.paths(), filtered.existing(),
                filtered.allPaths(), filtered.existingIds(), Map.copyOf(byId));
    }

    static Preview filter(PlaylistText.Result result, Map<String, String> paths, Set<String> existing) {
        var ids = result.ids().stream().filter(id -> !existing.contains(id)).toList();
        // 过滤掉已在目标歌单中的相似候选，避免重复弹窗询问。
        List<PlaylistText.Suggestion> filteredSuggestions = new ArrayList<>();
        for (var s : result.suggestions()) {
            var remaining = s.candidates().stream()
                    .filter(t -> !existing.contains(t.id()) && !result.ids().contains(t.id()))
                    .toList();
            if (!remaining.isEmpty()) {
                filteredSuggestions.add(new PlaylistText.Suggestion(s.line(), s.query(), s.reason(), remaining));
            }
        }
        var selected = new PlaylistText.Result(ids, result.issues(), result.duplicates(), result.encoding(),
                result.named(), List.copyOf(filteredSuggestions), result.lines());
        Map<String, String> safePaths = paths == null ? Map.of() : Map.copyOf(paths);
        Set<String> safeExisting = existing == null ? Set.of() : Set.copyOf(existing);
        return new Preview(selected, orderedPaths(ids, paths), result.ids().size() - ids.size(), safePaths, safeExisting);
    }

    static Preview applySuggestions(Preview base, Map<Integer, PlaylistText.Track> accepted) {
        if (accepted == null || accepted.isEmpty()) return base;
        var merged = PlaylistText.applySuggestions(base.result(), accepted);
        Map<String, String> pathMap = new HashMap<>(base.allPaths());
        Map<String, PlaylistText.Track> trackMap = new HashMap<>(base.tracksById());
        for (var t : accepted.values()) {
            if (t != null && t.id() != null) {
                trackMap.putIfAbsent(t.id(), t);
                if (t.path() != null && !t.path().isBlank()) pathMap.putIfAbsent(t.id(), t.path());
            }
        }
        var ids = merged.ids().stream().filter(id -> !base.existingIds().contains(id)).toList();
        var remainingSuggestions = merged.suggestions().stream()
                .map(s -> new PlaylistText.Suggestion(s.line(), s.query(), s.reason(),
                        s.candidates().stream().filter(t -> !ids.contains(t.id()) && !base.existingIds().contains(t.id())).toList()))
                .filter(s -> !s.candidates().isEmpty())
                .toList();
        var result = new PlaylistText.Result(ids, merged.issues(), merged.duplicates(), merged.encoding(),
                merged.named(), remainingSuggestions, merged.lines());
        return new Preview(result, orderedPaths(ids, pathMap),
                base.existing() + (merged.ids().size() - ids.size()),
                Map.copyOf(pathMap), base.existingIds(), Map.copyOf(trackMap));
    }

    static Preview removeTracks(Preview base, Set<String> removeIds) {
        if (removeIds == null || removeIds.isEmpty()) return base;
        var updated = PlaylistText.removeMatched(base.result(), removeIds);
        return new Preview(updated, orderedPaths(updated.ids(), base.allPaths()),
                base.existing(), base.allPaths(), base.existingIds(), base.tracksById());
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

    List<PlaylistText.Track> tracks(String id) throws Exception {
        check(false);
        var ids = new Playlists().trackIds(id);
        if (ids.isEmpty()) throw new IllegalArgumentException("歌单中没有可导出的歌曲。");
        return orderedTracks(ids, library());
    }

    static List<PlaylistText.Track> orderedTracks(List<String> ids, List<PlaylistText.Track> library) {
        Map<String, PlaylistText.Track> byId = new HashMap<>(library.size());
        for (var track : library) byId.put(track.id(), track);
        List<PlaylistText.Track> ordered = new ArrayList<>(ids.size());
        int missing = 0;
        for (String id : ids) {
            var track = byId.get(id);
            if (track == null) missing++;
            else ordered.add(track);
        }
        if (missing != 0) throw new IllegalArgumentException("有 " + missing + " 首歌曲已不在曲库中，请刷新后重试。");
        return List.copyOf(ordered);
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

    void saveNames(Path destination, List<PlaylistText.Track> tracks) throws IOException {
        String data = PlaylistText.exportNames(tracks);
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
