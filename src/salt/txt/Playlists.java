package salt.txt;

import androidx.room.RoomDatabaseKt;
import androidx.room.Transactor;
import com.xuncorp.spw.workshop.api.SpwPlugin;
import com.xuncorp.voxzen.data.AppDatabase;
import com.xuncorp.voxzen.data.entity.Playlist;
import com.xuncorp.voxzen.data.entity.PlaylistWithOrderedTracks;
import com.xuncorp.voxzen.data.entity.Track;
import com.xuncorp.voxzen.data.entity.TrackInPlaylist;
import kotlin.coroutines.Continuation;
import kotlin.coroutines.EmptyCoroutineContext;
import kotlin.jvm.functions.Function2;
import kotlinx.coroutines.BuildersKt;
import kotlinx.coroutines.flow.Flow;
import kotlinx.coroutines.flow.FlowKt;

import java.lang.reflect.Method;
import java.util.*;

/**
 * SPW 1.20.0 专用。Workshop 的 Library 只提供曲库查询，歌单走宿主的
 * Repository。调用方先核验读库权限，在后台线程运行，绝不自行打开 spw.db。
 */
final class Playlists {
    record ListInfo(String id, String name) {}

    private static final String UI = "androidx.compose.ui.";
    private static final String REPO = UI + "\u095a";
    private static final String COVER_MANAGER = UI + "\u01e9";
    private static final String COVER_PATH = UI + "\u07e7";
    private static final String FIRST = "\u037f";
    private static final String SECOND = "\u0528";
    private static final String THIRD = "\u0529";
    private final Object isolatedRepo;

    Playlists() { isolatedRepo = null; }

    // 测试传入绑定了 Room 内存库的宿主 Repository，避免初始化真实库的单例。
    Playlists(Object isolatedRepo) { this.isolatedRepo = Objects.requireNonNull(isolatedRepo); }

    private static Class<?> host(String name) throws ClassNotFoundException {
        return Class.forName(name, false, SpwPlugin.class.getClassLoader());
    }

    private Object repository() throws ReflectiveOperationException {
        if (isolatedRepo != null) return isolatedRepo;
        return host(REPO + "$" + FIRST).getMethod(FIRST).invoke(null);
    }

    private static <T> T first(Flow<T> flow) throws InterruptedException {
        return BuildersKt.runBlocking(EmptyCoroutineContext.INSTANCE, (scope, k) -> FlowKt.first(flow, k));
    }

    @SuppressWarnings("unchecked")
    List<ListInfo> all() throws Exception {
        Object repo = repository();
        var available = (Flow<List<Playlist>>) host(REPO).getMethod(FIRST).invoke(repo);
        return first(available).stream().sorted(Comparator.comparingInt(Playlist::getOrder))
                .map(p -> new ListInfo(p.getId(), p.getTitle())).toList();
    }

    @SuppressWarnings("unchecked")
    private PlaylistWithOrderedTracks snapshot(String playlistId) throws Exception {
        var flow = (Flow<PlaylistWithOrderedTracks>) host(REPO).getMethod(SECOND, String.class)
                .invoke(repository(), Objects.requireNonNull(playlistId));
        var data = first(flow);
        if (data == null || !playlistId.equals(data.getPlaylist().getId())) {
            throw new IllegalStateException("歌单已不存在，请重新选择");
        }
        return data;
    }

    @SuppressWarnings("unchecked")
    List<String> trackIds(String playlistId) throws Exception {
        var data = snapshot(playlistId);
        // Repository 返回的关联行没有排序，按歌单界面当前的排序方式处理。
        Playlist playlist = data.getPlaylist();
        var rows = data.getTracks();
        boolean descending = playlist.getTrackSortDescending();
        int sort = playlist.getTrackSort();
        Comparator<TrackInPlaylist> by;
        if (sort == 0) { // Custom
            by = Comparator.comparingInt(row -> row.getPlaylistTrack().getOrder());
        } else if (sort >= 12 || sort < 0) { // AddedToPlaylistTime 或宿主的默认排序
            by = Comparator.comparingLong(row -> row.getPlaylistTrack().getAddedTime());
            if (descending) by = by.reversed();
        } else {
            // 复用宿主的标题拼音、文件名、专辑等分组和排序规则。
            var type = host(UI + "\u0115");
            var group = host(UI + "\u10dc").getMethod(descending ? FIRST : SECOND, List.class, type);
            var tracks = rows.stream().map(TrackInPlaylist::getTrack).toList();
            var groups = (Map<?, List<Track>>) group.invoke(null, tracks, type.getEnumConstants()[sort]);
            var ids = groups.values().stream().flatMap(List::stream).map(Track::getId).toList();
            if (ids.size() != rows.size()) throw new IllegalStateException("歌单分组数量异常，已取消导出");
            return ids;
        }
        return rows.stream().sorted(by).map(row -> row.getTrack().getId()).toList();
    }

    private static Object invoke(Method method, Object receiver, Object... args) {
        try {
            return method.invoke(receiver, args);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("调用播放器曲库接口失败", e);
        }
    }

    private static List<Track> resolve(AppDatabase db, List<String> ids) throws Exception {
        // 预览使用公开 Library 的快照。确认后重新取得事务要求的宿主 Track 对象。
        Object dao = AppDatabase.class.getMethod(THIRD).invoke(db);
        Method select = dao.getClass().getMethod(FIRST, Continuation.class);
        List<Track> tracks = BuildersKt.runBlocking(EmptyCoroutineContext.INSTANCE,
                (scope, k) -> invoke(select, dao, k));
        var wanted = new HashSet<>(ids);
        var found = new HashMap<String, Track>();
        for (var track : tracks) {
            if (wanted.contains(track.getId())) found.put(track.getId(), track);
        }
        if (found.size() != wanted.size()) throw new IllegalStateException("曲库已变化，请重新导入");
        return ids.stream().map(found::get).toList();
    }

    private static void beforeWrite(Runnable verifyWrite) throws InterruptedException {
        // 大曲库解析期间有可能停用模组或撤销权限。最后一次核验紧邻提交。
        verifyWrite.run();
        if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
    }

    /** 只调用宿主的添加操作，已有曲目不移动。返回本次实际新增的数量。 */
    int append(String playlistId, List<String> trackIds, Runnable verifyWrite) throws Exception {
        var data = snapshot(playlistId);
        var playlist = data.getPlaylist();
        if (!"local".equals(playlist.getScopeId())) throw new IllegalArgumentException("仅支持本地歌单");
        var pending = new LinkedHashSet<>(trackIds);
        for (var row : data.getTracks()) pending.remove(row.getTrack().getId());
        if (pending.isEmpty()) return 0;

        Object repo = repository();
        var type = host(REPO);
        var db = (AppDatabase) type.getMethod(SECOND, type).invoke(null, repo);
        List<String> ids = List.copyOf(pending);
        // 宿主按批次倒序分配递增的排序值和加入时间。默认倒序时新歌在前，
        // 手动排序和加入时间升序时反向传参，让新歌在原有歌曲之后依次显示。
        if (playlist.getTrackSort() == 0 ||
                (playlist.getTrackSort() == 12 && !playlist.getTrackSortDescending())) {
            ids = ids.reversed();
        }
        var tracks = resolve(db, ids);
        Method add = type.getMethod(FIRST, List.class, Playlist.class, Continuation.class);
        beforeWrite(verifyWrite);
        List<Long> rows = BuildersKt.runBlocking(EmptyCoroutineContext.INSTANCE,
                (scope, k) -> invoke(add, repo, tracks, playlist, k));
        // 预览后若有其他操作同时添加了相同曲目，宿主返回 -1 表示跳过。
        int added = (int) rows.stream().filter(row -> row != -1L).count();
        if (added > 0) ensureCover(playlist, tracks);
        return added;
    }

    private static boolean hasCoverFile(String coverPath) {
        if (coverPath == null || coverPath.isBlank()) return false;
        try {
            var file = java.nio.file.Path.of(coverPath);
            return java.nio.file.Files.isRegularFile(file) && java.nio.file.Files.size(file) > 0;
        } catch (Exception ignored) {
            return false;
        }
    }

    /** 调用宿主 PlaylistManager 自动从导入曲目生成歌单封面，绝不覆盖用户手动编辑的封面。 */
    private void ensureCover(Playlist playlist, List<Track> tracks) {
        if (isolatedRepo != null || playlist == null || tracks.isEmpty() || playlist.isUserEditedCover()) return;
        try {
            String coverPath = (String) host(COVER_PATH).getMethod(FIRST, Playlist.class).invoke(null, playlist);
            if (hasCoverFile(coverPath)) return;
            Method updateCover = host(COVER_MANAGER).getMethod(FIRST, Playlist.class, Track.class, Continuation.class);
            int limit = Math.min(tracks.size(), 10);
            for (int i = 0; i < limit; i++) {
                Track track = tracks.get(i);
                BuildersKt.runBlocking(EmptyCoroutineContext.INSTANCE,
                        (scope, k) -> invoke(updateCover, null, playlist, track, k));
                if (hasCoverFile(coverPath)) return;
            }
        } catch (Exception | LinkageError e) {
            Plugin.note("cover: " + e.getClass().getSimpleName());
        }
    }

    void create(String name, List<String> trackIds) throws Exception {
        create(name, trackIds, () -> {});
    }

    @SuppressWarnings("unchecked")
    void create(String name, List<String> trackIds, Runnable verifyWrite) throws Exception {
        name = name.strip();
        if (name.isEmpty() || name.contains("\n") || name.contains("\r"))
            throw new IllegalArgumentException("请输入有效的歌单名称");
        List<String> ids = List.copyOf(new LinkedHashSet<>(trackIds));
        if (ids.isEmpty()) throw new IllegalArgumentException("没有可导入的歌曲");
        for (var info : all()) {
            if (info.name().strip().equalsIgnoreCase(name))
                throw new IllegalArgumentException("已有同名歌单，请换一个名称");
        }
        Object repo = repository();
        var type = host(REPO);
        var db = (AppDatabase) type.getMethod(SECOND, type).invoke(null, repo);
        var tracks = resolve(db, ids);

        // “新建歌单”入口固定传空列表。沿用同一事务体，直接传入已匹配的歌曲，
        // 由宿主一次生成歌单、同步关联和排序键。失败不重试，避免重复创建。
        var create = host(REPO + "$\u052c").getDeclaredConstructor(
                type, String.class, String.class, List.class, Continuation.class);
        create.setAccessible(true);
        var transaction = (Function2<Transactor, Continuation<? super Playlist>, Object>)
                create.newInstance(repo, name, "", tracks, null);
        beforeWrite(verifyWrite);
        Playlist created = BuildersKt.runBlocking(EmptyCoroutineContext.INSTANCE,
                (scope, k) -> RoomDatabaseKt.useWriterConnection(db, transaction, k));
        if (created == null || !name.equals(created.getTitle())) {
            throw new IllegalStateException("无法确认创建结果，请先检查播放器中的歌单");
        }
        ensureCover(created, tracks);
    }
}
