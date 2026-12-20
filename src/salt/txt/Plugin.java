package salt.txt;

import com.xuncorp.spw.workshop.api.*;
import java.awt.EventQueue;
import java.awt.event.KeyEvent;
import java.nio.file.*;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import static com.xuncorp.spw.workshop.api.PluginPermission.*;

/** SPW manages the registration handles, including failed starts and permission revocation. */
public final class Plugin extends SpwPlugin {
    private static volatile Session session;
    private static final Set<String> events = ConcurrentHashMap.newKeySet();
    static boolean running() { return session != null; }

    // 仅记录本次启用各入口第一次命中，不记录曲库、文件名或用户输入。
    static void note(String stage) {
        if (session == null || !events.add(stage)) return;
        java.util.concurrent.CompletableFuture.runAsync(() -> {
            try {
                Path dir = Path.of(System.getenv("LOCALAPPDATA"), "SaltTxtPlaylist");
                Files.createDirectories(dir);
                Files.writeString(dir.resolve("activity.log"), java.time.Instant.now() + " " + stage + "\n",
                        StandardOpenOption.CREATE, StandardOpenOption.APPEND);
            } catch (Exception ignored) {}
        });
    }

    public static void openImport() { run(TransferWindow.Mode.CREATE); }
    public static void openAppend() { run(TransferWindow.Mode.ADD); }
    public static void openExport() { run(TransferWindow.Mode.EXPORT); }
    private static void run(TransferWindow.Mode mode) {
        var current = session;
        if (current != null) current.open(mode, null);
        else WorkshopApi.ui().toast("请先在 SPW 1.20.0 启用 TXT 歌单", WorkshopApi.Ui.ToastType.Warning);
    }

    public Plugin(PluginContext context) { super(context); }

    @Override public void start() {
        String version = getPluginContext().getSpwVersion();
        if (!version.matches("1\\.20\\.0(?:[ +\\-].*)?")) {
            WorkshopApi.ui().toast("TXT 歌单仅适配 SPW 1.20.0，当前版本 " + version,
                    WorkshopApi.Ui.ToastType.Warning);
            return;
        }
        Session current = new Session();
        session = current;
        events.clear();
        note("start " + getPluginContext().getPluginVersion());
        try {
            var manager = WorkshopApi.manager();
            if (manager.isPermissionGranted(KEY_BINDINGS)) {
                var keys = manager.getKeyBindingManager();
                int mods = ActionShortcut.CONTROL | ActionShortcut.ALT;
                keys.register("import-txt", "从 TXT 新建歌单", new ActionShortcut(KeyEvent.VK_I, mods),
                        false, current::importTxt);
                keys.register("export-txt", "导出 TXT 歌单", new ActionShortcut(KeyEvent.VK_E, mods),
                        false, () -> current.exportTxt(null));
            }
            if (manager.isPermissionGranted(CLASS_TRANSFORM)) {
                current.sidebar = new Sidebar(current::importTxt, current::exportTxt,
                        id -> current.open(TransferWindow.Mode.ADD, id));
                var registrar = WorkshopApi.hookRegistrar();
                for (var target : current.sidebar.targets()) {
                    target.install(registrar);
                    note("registered " + target.method().getName());
                }
            } else {
                WorkshopApi.ui().toast("TXT 歌单未获得界面 Hook 权限，右键入口不可用", WorkshopApi.Ui.ToastType.Warning);
            }
        } catch (ReflectiveOperationException | IllegalArgumentException | LinkageError failure) {
            note("registration error " + failure.getClass().getSimpleName() + " " + failure.getStackTrace()[0]);
            if (current.sidebar != null) current.sidebar.close();
            WorkshopApi.ui().toast("TXT 歌单侧栏适配失败，请从模组配置打开", WorkshopApi.Ui.ToastType.Warning);
            System.err.println("[salt.txt] Sidebar unavailable: " + failure);
        } catch (RuntimeException e) {
            stop();
            throw e;
        }
    }

    @Override public void stop() {
        var old = session;
        session = null;
        if (old != null) old.close();
    }

    private static final class Session {
        private volatile boolean active = true;
        private Sidebar sidebar;
        private TransferWindow window;

        void importTxt() { open(TransferWindow.Mode.CREATE, null); }
        void exportTxt(String id) { open(TransferWindow.Mode.EXPORT, id); }

        private void open(TransferWindow.Mode mode, String id) {
            EventQueue.invokeLater(() -> {
                if (!active) return;
                if (window != null && window.isDisplayable()) {
                    window.toFront();
                    return;
                }
                window = new TransferWindow(() -> active);
                window.open(mode, id);
            });
        }

        void close() {
            active = false;
            if (sidebar != null) sidebar.close();
            EventQueue.invokeLater(() -> {
                if (window != null) window.dispose();
                if (!running()) PlayerTheme.reset();
            });
        }
    }
}
