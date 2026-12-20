package salt.txt;

import com.xuncorp.spw.workshop.api.*;
import com.xuncorp.spw.workshop.api.hook.*;
import java.lang.reflect.Proxy;
import org.pf4j.*;
import java.lang.reflect.Modifier;
import java.net.URI;
import java.nio.file.*;
import java.util.*;
import java.util.jar.Manifest;
import java.util.zip.ZipFile;

/** 独立 JVM 读取成品。用测试替身记录注册请求，不启动真实播放器。 */
public final class PackageTest {
    private static final class Recorder extends HookRegistrar {
        int count;
        public HookHandle hookMethod(String owner, String name, List<String> types, MethodHook callback) {
            count++;
            return () -> {};
        }
        public HookHandle replaceComposable(String a, String b, String c, List<String> d, int e, ComposableHook f) {
            throw new AssertionError();
        }
        public HookHandle afterComposable(String a, String b, String c, List<String> d, int e, ComposableHook f) {
            throw new AssertionError();
        }
        public <S> HookHandle appendContent(String a, String b, String c, String d, Class<S> s,
                                           List<String> types, int priority, ContentHook<S> content) {
            throw new AssertionError();
        }
    }
    private static <T> T proxy(Class<T> type, Map<String,Object> values) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(),new Class<?>[]{type},(o,m,args)-> {
            if (!values.containsKey(m.getName())) throw new AssertionError(m.getName());
            return values.get(m.getName());
        }));
    }
    private static void lifecycle(SpwPlugin plugin) {
        var recorder = new Recorder();
        var actions = new HashSet<String>();
        var keys = new KeyBindingManager() {
            public AutoCloseable register(String id,String title,ActionShortcut shortcut,boolean global,Runnable fn) {
                if (global || !actions.add(id)) throw new AssertionError(id);
                return () -> actions.remove(id);
            }
            public void unregister(String id) { actions.remove(id); }
        };
        var manager = proxy(WorkshopApi.Manager.class,Map.of("getKeyBindingManager",keys,"isPermissionGranted",true));
        // 仅为这个独立测试进程提供宿主接口，不连接实际播放器。
        WorkshopApi.Companion.setInstance(proxy(WorkshopApi.class, Map.of("getManager",manager,"getHookRegistrar",recorder)));
        plugin.start();
        if (recorder.count != 2 || !actions.equals(Set.of("import-txt","export-txt"))) throw new AssertionError("start");
        plugin.stop();
    }
    public static void main(String[] args) throws Exception {
        Path file = Path.of(args[0]);
        try (var zip = new ZipFile(file.toFile())) {
            var mf = new Manifest(zip.getInputStream(zip.getEntry("classes/META-INF/MANIFEST.MF")));
            var attributes = mf.getMainAttributes();
            if (!"TXT 歌单导入导出".equals(attributes.getValue("Plugin-Name"))) throw new AssertionError("name");
            if (!"library-read,library-write,class-transform,key-bindings".equals(attributes.getValue("Plugin-Permissions")))
                throw new AssertionError("permissions");
            if (zip.getEntry("classes/preference_config.json") == null) throw new AssertionError("preferences");
            var dir = Files.createTempDirectory("spw-load-");
            var classes = dir.resolve("classes");
            Files.createDirectories(classes.resolve("META-INF"));
            Files.copy(zip.getInputStream(zip.getEntry("classes/META-INF/MANIFEST.MF")), classes.resolve("META-INF/MANIFEST.MF"));
            var descriptor = new ManifestPluginDescriptorFinder().find(dir);
            if (!"local.salt.txtplaylist".equals(descriptor.getPluginId())) throw new AssertionError("id");
            try (var loader = new PluginClassLoader(new WorkshopPluginManager(dir), descriptor, SpwPlugin.class.getClassLoader())) {
                loader.addURL(URI.create("jar:" + file.toUri() + "!/classes/").toURL());
                int loaded = 0;
                for (var entry : Collections.list(zip.entries())) {
                    String name = entry.getName();
                    if (entry.isDirectory() || name.equals("classes/META-INF/MANIFEST.MF")
                            || name.equals("classes/preference_config.json")) continue;
                    if (!name.matches("classes/salt/txt/[A-Za-z0-9$]+\\.class") || name.contains("Test"))
                        throw new AssertionError("unexpected: " + name);
                    var c = loader.loadClass(name.substring(8, name.length()-6).replace('/','.'));
                    if (c.getClassLoader() != loader) throw new AssertionError("parent loaded " + c);
                    loaded++;
                }
                var type = loader.loadClass(descriptor.getPluginClass()).asSubclass(SpwPlugin.class);
                var context = new PluginContext(descriptor.getPluginId(), descriptor.getVersion(),
                        dir.toString(), "1.20.0", Channel.Steam);
                var plugin = type.getConstructor(PluginContext.class).newInstance(context);
                for (String name : List.of("openImport", "openAppend", "openExport"))
                    if (!Modifier.isStatic(type.getMethod(name).getModifiers())) throw new AssertionError(name);
                lifecycle(plugin);
                System.out.println("PackageTest OK: PF4J loaded " + loaded + " classes, start/stop with mock API, 2 hooks + 2 shortcuts");
            }
        }
    }
}
