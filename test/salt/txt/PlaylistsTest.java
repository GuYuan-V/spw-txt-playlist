package salt.txt;

import androidx.room.RoomDatabase;
import androidx.room.RoomDatabaseKt;
import androidx.room.TransactorKt;
import androidx.sqlite.SQLiteDriver;
import com.xuncorp.spw.workshop.api.PlaybackExtensionPoint;
import com.xuncorp.spw.workshop.api.SpwPlugin;
import com.xuncorp.voxzen.data.AppDatabase;
import com.xuncorp.voxzen.data.AppDatabase_Impl;
import com.xuncorp.voxzen.data.entity.ReplayGain;
import com.xuncorp.voxzen.data.entity.Track;
import kotlin.Unit;
import kotlin.coroutines.EmptyCoroutineContext;
import kotlin.jvm.internal.Reflection;
import kotlinx.coroutines.BuildersKt;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Objects;

import static java.nio.charset.StandardCharsets.UTF_8;

/** 使用播放器自带的 Room、歌单 Repository 和合成曲目。绝不访问实际曲库。 */
public final class PlaylistsTest {
    private static int checks;

    @SuppressWarnings("unchecked")
    private static AppDatabase memoryDatabase() throws Exception {
        var driver = (SQLiteDriver) Class.forName("androidx.sqlite.driver.bundled.\u0528")
                .getConstructor().newInstance();
        // Room 的空名称指定内存数据库。
        return new RoomDatabase.Builder<AppDatabase>(Reflection.getOrCreateKotlinClass(AppDatabase.class),
                null, AppDatabase_Impl::new).setDriver(driver).build();
    }

    private static void fixture(AppDatabase db, String sql) throws Exception {
        BuildersKt.<Unit>runBlocking(EmptyCoroutineContext.INSTANCE, (scope, k) ->
                RoomDatabaseKt.<Unit>useWriterConnection(db, (tr, ct) -> TransactorKt.execSQL(tr, sql, ct), k));
    }

    private static Playlists isolated(AppDatabase db) throws Exception {
        var loader = SpwPlugin.class.getClassLoader();
        Class<?> type = Class.forName("androidx.compose.ui.\u095a", false, loader);
        // 只检查正式入口签名，不调用会打开真实库的单例。
        var getter = Class.forName(type.getName() + "$\u037f", false, loader).getMethod("\u037f");
        equal(type, getter.getReturnType());
        equal(true, getter.canAccess(null));
        // 核对宿主歌单封面生成与路径解析入口签名，不触碰真实磁盘。
        var coverFn = Class.forName("androidx.compose.ui.\u01e9", false, loader)
                .getMethod("\u037f", com.xuncorp.voxzen.data.entity.Playlist.class, Track.class,
                        kotlin.coroutines.Continuation.class);
        equal(true, java.lang.reflect.Modifier.isStatic(coverFn.getModifiers()));
        var coverPathFn = Class.forName("androidx.compose.ui.\u07e7", false, loader)
                .getMethod("\u037f", com.xuncorp.voxzen.data.entity.Playlist.class);
        equal(true, java.lang.reflect.Modifier.isStatic(coverPathFn.getModifiers()));
        equal(String.class, coverPathFn.getReturnType());
        var constructor = type.getDeclaredConstructor(AppDatabase.class);
        constructor.setAccessible(true);
        return new Playlists(constructor.newInstance(db));
    }

    private static void libraryPath() throws Exception {
        // 宿主的 MediaItem 转换保留百分号、加号与空格，不按 URL 二次解码。
        var convert = Class.forName("androidx.compose.ui.\u0240").getMethod("\u037f", Track.class);
        var track = new Track("id", "标题", "", "", "", "", 0, 0, false, 0, 0,
                "file:///D:/Music/现场 + %20.flac", true, 0, 0, 0, 0, 0, 0, 0, 0, new ReplayGain(), "");
        var item = (PlaybackExtensionPoint.MediaItem) convert.invoke(null, track);
        equal("D:\\Music\\现场 + %20.flac", item.getPath());
    }

    private static void localScope(AppDatabase db) throws Exception {
        fixture(db, "INSERT OR IGNORE INTO SyncScope VALUES(" +
                "'local','None','LocalOnly','','NotConfigured','','','','',x'',0,'NotStarted','','None')");
    }

    private static void seed(AppDatabase db) throws Exception {
        localScope(db);
        for (String id : List.of("A", "B", "C", "D")) {
            fixture(db, ("INSERT INTO Track VALUES('@','@','Artist','Album','','',0,0,0,0,0," +
                    "'D:/Music/@.flac',1,0,0,0,0,0,0,0,0,'',0,0,0,0)").replace("@", id));
            // 留下一首没有关联记录的新曲目，验证宿主能在事务中自行建立关联。
            if (id.equals("A")) continue;
            fixture(db, ("INSERT INTO SyncTrack VALUES('sync@','local','sync@','@','Artist','Album'," +
                    "'','',0,0,0,'',0,'@','@',x'',x'')").replace("@", id));
        }
    }

    private static void equal(Object expected, Object actual) {
        if (!Objects.equals(expected, actual)) throw new AssertionError(expected + " != " + actual);
        checks++;
    }

    private interface Operation { void run() throws Exception; }
    private static void rejects(Class<? extends Exception> expected, Operation operation) throws Exception {
        try {
            operation.run();
            throw new AssertionError("未拒绝 " + expected);
        } catch (Exception e) {
            if (!expected.isInstance(e)) throw e;
            checks++;
        }
    }

    private static void additions() throws Exception {
        var db = memoryDatabase();
        try {
            seed(db);
            var lists = isolated(db);
            lists.create("原歌单", List.of("C", "A"));
            String id = lists.all().getFirst().id();
            var incoming = List.of("D", "A", "B", "C", "D");
            Runnable allowed = () -> {};
            rejects(IllegalStateException.class, () -> lists.append("missing", incoming, allowed));
            rejects(IllegalStateException.class, () -> lists.append(id, List.of("D", "missing"), allowed));
            rejects(IllegalStateException.class, () -> lists.append(id, incoming, () -> {
                throw new IllegalStateException("mod disabled");
            }));
            equal(List.of("C", "A"), lists.trackIds(id));
            equal(2, lists.append(id, incoming, allowed));
            equal(List.of("D", "B", "C", "A"), lists.trackIds(id));
            equal(0, lists.append(id, incoming.reversed(), allowed));
            equal(List.of("D", "B", "C", "A"), lists.trackIds(id));

            for (int sort : List.of(0, 12)) {
                String title = "追加测试" + sort;
                lists.create(title, List.of("A", "C"));
                String target = lists.all().stream().filter(p -> p.name().equals(title)).findFirst().orElseThrow().id();
                fixture(db, "UPDATE Playlist SET trackSort = " + sort + ", trackSortDescending = 0 " +
                        "WHERE title = '" + title + "'");
                equal(List.of("C", "A"), lists.trackIds(target));
                equal(2, lists.append(target, incoming, allowed));
                equal(List.of("C", "A", "D", "B"), lists.trackIds(target));
            }
            lists.create("追加回滚", List.of("C", "A"));
            var target = lists.all().stream().filter(p -> p.name().equals("追加回滚")).findFirst().orElseThrow();
            fixture(db, "CREATE TRIGGER fail_add BEFORE INSERT ON PlaylistTrack " +
                    "WHEN NEW.syncTrackId='syncD' BEGIN SELECT RAISE(ABORT, 'fixture rollback'); END");
            rejects(androidx.sqlite.SQLiteException.class, () -> lists.append(target.id(), incoming, allowed));
            equal(List.of("C", "A"), lists.trackIds(target.id()));
            equal(List.of("D", "B", "C", "A"), lists.trackIds(id));
        } finally {
            db.close();
        }
    }

    /** 可选真机导出样本。反向构造 Windows 曲库，再经宿主添加、查询及排序后逐字节比对。 */
    private static void roundTrip(Path sample) throws Exception {
        var original = Files.readAllBytes(sample);
        var files = Files.readAllLines(sample, UTF_8).stream().map(Path::of).toList();
        if (files.isEmpty()) throw new AssertionError("手机样本为空");
        Path root = files.getFirst().getParent();
        for (Path path : files) {
            if (path.getParent() == null || path.getRoot() == null) throw new AssertionError("需要绝对路径");
            while (root != null && !path.getParent().startsWith(root)) root = root.getParent();
            if (root == null) throw new AssertionError("无法识别手机根目录");
        }
        var windows = Path.of("D:/Sample Library");
        var paths = new LinkedHashMap<String, String>();
        var library = new ArrayList<PlaylistText.Track>();
        var db = memoryDatabase();
        try {
            localScope(db);
            for (Path file : files) {
                String id = "track" + (files.size() - paths.size());
                String path = windows.resolve(root.relativize(file)).toString();
                paths.put(id, path);
                library.add(new PlaylistText.Track(id, path));
                fixture(db, "INSERT INTO Track VALUES('" + id + "','" + id + "'," +
                        "'Artist','Album','','',0,0,0,0,0,'" + path.replace("'", "''") +
                        "',1,0,0,0,0,0,0,0,0,'',0,0,0,0)");
            }
            var input = PlaylistText.read(sample, library.reversed());
            equal(0, input.issues().size());
            equal(0, input.duplicates());
            equal(List.copyOf(paths.keySet()), input.ids());
            var lists = isolated(db);
            lists.create("测试歌单", input.ids());
            var readBack = lists.trackIds(lists.all().getFirst().id());
            equal(input.ids(), readBack);
            var ordered = readBack.stream().map(paths::get).toList();
            String text = PlaylistText.export(ordered, windows.toString(), root.toString().replace('\\', '/'));
            equal(-1, Arrays.mismatch(original, text.getBytes(UTF_8)));
            System.out.printf("Room round trip %s: %d tracks, %d identical bytes%n",
                    sample.getFileName(), readBack.size(), original.length);
        } finally {
            db.close();
        }
    }

    public static void main(String[] args) throws Exception {
        libraryPath();
        additions();
        for (String arg : args) roundTrip(Path.of(arg));
        var db = memoryDatabase();
        try {
            seed(db);
            var playlists = isolated(db);
            equal(List.of(), playlists.all());
            rejects(IllegalArgumentException.class, () -> playlists.create(" ", List.of("A")));
            rejects(IllegalArgumentException.class, () -> playlists.create("空歌单", List.of()));
            rejects(IllegalStateException.class, () -> playlists.create("过期", List.of("A", "missing")));
            rejects(IllegalStateException.class, () -> playlists.trackIds("missing"));
            rejects(IllegalStateException.class, () -> playlists.create("已停用", List.of("A"), () -> {
                throw new IllegalStateException("mod disabled");
            }));
            equal(List.of(), playlists.all());

            playlists.create(" 我的歌单 ", List.of("C", "A", "D", "B", "C"));
            var lists = playlists.all();
            equal(1, lists.size());
            var first = lists.getFirst();
            equal("我的歌单", first.name());
            equal(List.of("C", "A", "D", "B"), playlists.trackIds(first.id()));
            rejects(IllegalArgumentException.class, () -> playlists.create("我的歌单", List.of("B")));
            equal(lists, playlists.all());

            fixture(db, "UPDATE Playlist SET trackSort = 12, trackSortDescending = 0");
            equal(List.of("B", "D", "A", "C"), playlists.trackIds(first.id()));
            fixture(db, "UPDATE Playlist SET trackSort = 0");
            equal(List.of("B", "D", "A", "C"), playlists.trackIds(first.id()));
            fixture(db, "UPDATE Playlist SET trackSort = 1, trackSortDescending = 1");
            equal(List.of("D", "C", "B", "A"), playlists.trackIds(first.id()));
            fixture(db, "UPDATE Playlist SET trackSortDescending = 0");
            equal(List.of("A", "B", "C", "D"), playlists.trackIds(first.id()));

            // 让创建歌单后的关联插入失败，验证宿主事务能回滚歌单本身。
            fixture(db, "CREATE TRIGGER fail_relation BEFORE INSERT ON PlaylistTrack " +
                    "BEGIN SELECT RAISE(ABORT, 'fixture rollback'); END");
            rejects(androidx.sqlite.SQLiteException.class, () -> playlists.create("回滚", List.of("D", "A")));
            equal(lists, playlists.all());
            equal(List.of("A", "B", "C", "D"), playlists.trackIds(first.id()));
            System.out.println("PlaylistsTest passed: " + checks + " checks (Room in memory)");
        } finally {
            db.close();
        }
    }
}
