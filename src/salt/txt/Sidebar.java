package salt.txt;

import androidx.compose.runtime.Composer;
import androidx.compose.ui.graphics.vector.ImageVector;
import androidx.compose.material.icons.Icons;
import androidx.compose.material.icons.outlined.AddKt;
import androidx.compose.ui.node.DelegatableNode;
import kotlin.jvm.functions.Function1;
import androidx.compose.material.icons.outlined.FileDownloadKt;
import androidx.compose.material.icons.outlined.PlaylistAddKt;
import androidx.compose.ui.Modifier;
import androidx.compose.ui.input.pointer.*;
import java.awt.event.MouseEvent;
import com.moriafly.salt.ui.popup.*;
import com.xuncorp.spw.workshop.api.SpwPlugin;
import com.xuncorp.spw.workshop.api.hook.*;
import com.xuncorp.voxzen.data.entity.Playlist;
import kotlin.Unit;
import kotlin.jvm.functions.Function0;

import java.lang.reflect.Method;
import java.util.*;
import java.util.function.Consumer;

/** 只适配 SPW 1.20.0。所有宿主混淆名集中在此处，更新时按完整签名复查。 */
final class Sidebar {
    private static final String UI = "androidx.compose.ui.";
    private static final String SECOND = "\u0528";
    private static final String SIDEBAR = UI + "\u09dd";
    private static final String ROUTE_ITEM = UI + "\u02ad$\u052a";
    private static final String NEW = "com.xuncorp.voxzen.ui.navigation.ScreenRoute$NewPlaylist";
    private static final String IMPORT = "com.xuncorp.voxzen.ui.navigation.ScreenRoute$ImportPlaylist";

    private final Method route, playlist, text, icon, size;
    private record SavedMenu(List<?> original, List<MenuEntry> displayed) {}
    private final java.lang.reflect.Field menuEntries;
    private final Map<Object, SavedMenu> pages = new WeakHashMap<>();
    private final ImportMenu popup = new ImportMenu();
    private final List<Target> targets;
    private volatile boolean active = true;

    record Target(Method method, MethodHook callback) {
        void install(HookRegistrar hooks) {
            hooks.hookMethod(method.getDeclaringClass().getName(), method.getName(),
                    Arrays.stream(method.getParameterTypes()).map(Class::getName).toList(), callback);
        }
    }

    private static Class<?> host(String name) throws ClassNotFoundException {
        return Class.forName(name, false, SpwPlugin.class.getClassLoader());
    }

    Sidebar(Runnable openFile, Consumer<String> export, Consumer<String> add) throws ReflectiveOperationException {
        this(openFile, export, add, null);
    }

    Sidebar(Runnable openFile, Consumer<String> export, Consumer<String> add,
            ImportMenu.Presenter presenter) throws ReflectiveOperationException {
        var sidebar = host(SIDEBAR);
        var menuPage = host("com.moriafly.salt.ui.popup.MenuPage");
        menuEntries = menuPage.getDeclaredField("entries");
        if (menuEntries.getType() != List.class || !menuEntries.trySetAccessible())
            throw new IllegalAccessException("MenuPage.entries");
        route = host(ROUTE_ITEM).getMethod(SECOND);
        playlist = host(UI + "\u02ad$\u0529").getMethod(SECOND);
        var node = host("androidx.compose.foundation.ClickableNode");
        var getter = node.getSuperclass().getDeclaredMethod("getOnClick");
        var enabled = node.getSuperclass().getDeclaredMethod("getEnabled");
        getter.setAccessible(true);
        enabled.setAccessible(true);
        var button = PointerEvent.class.getMethod("getButton-RaE_XpY");
        var type = PointerEvent.class.getMethod("getType-7fucELk");
        var secondary = host(UI+"input.pointer.PointerButton_skikoKt")
                .getMethod("isSecondary-_2OYLqQ", PointerButton.class);
        var release = PointerEventType.Companion.getClass().getMethod("getRelease-7fucELk")
                .invoke(PointerEventType.Companion);
        text = Arrays.stream(host("com.moriafly.salt.ui.TextKt").getMethods())
                .filter(m -> m.getName().equals("Text--4IGK_g") && m.getParameterCount() == 21
                        && m.getParameterTypes()[0] == String.class && m.getParameterTypes()[17] == Composer.class)
                .findFirst().orElseThrow(() -> new NoSuchMethodException("Salt Text"));
        icon = host("com.moriafly.salt.ui.IconKt").getMethod("Icon-ww6aTOc",ImageVector.class,String.class,
                Modifier.class,long.class,Composer.class,int.class,int.class);
        size = host("androidx.compose.foundation.layout.SizeKt").getMethod("size-3ABfNKs",Modifier.class,float.class);
        targets = List.of(
            // 启用前已创建的侧栏不会重新调用 clickable 工厂，直接处理命中节点的鼠标事件。
            new Target(node.getDeclaredMethod("onPointerEvent-H0pRuoY", PointerEvent.class,
                    PointerEventPass.class, long.class), new MethodHook() {
                public void after(MethodHookParam call) {
                    if (!active || call.getThrowable() != null || call.isOriginalSkipped()
                            || call.getArgs()[1] != PointerEventPass.Main) return;
                    var event = (PointerEvent)call.getArgs()[0];
                    if (!release.equals(invoke(type,event))) return;
                    PlayerTheme.observe(call.getThisObject());
                    if (!(event.getNativeEvent() instanceof MouseEvent mouse && mouse.getButton() == MouseEvent.BUTTON3)
                            && !Boolean.TRUE.equals(invoke(secondary,null,invoke(button,event)))) return;
                    var current = call.getThisObject();
                    if (!Boolean.TRUE.equals(invoke(enabled,current))) return;
                    var click = invoke(getter,current);
                    if (click == null || click.getClass().getNestHost() != sidebar) return;
                    Object screen = capturedItem(click, route);
                    if (screen == null) return;
                    String name = screen.getClass().getName();
                    if (NEW.equals(name) || IMPORT.equals(name)) {
                        Plugin.note("route: menu");
                        var source = event.getNativeEvent() instanceof MouseEvent mouse ? mouse : null;
                        Runnable create = () -> {
                            if (active) ((Function0<?>) click).invoke();
                        };
                        Runnable load = () -> {
                            if (active) {
                                Plugin.note("route: import");
                                openFile.run();
                            }
                        };
                        if (presenter != null) presenter.show(source,create,load);
                        else popup.open((DelegatableNode)current,event,importItems(create,load),() -> active);
                    }
                }
            }),
            // SPW 1.20.0 的普通方法 Hook 会丢弃 after 中的返回值替换。
            // 在读取前仅替换当前歌单页面的列表，保留宿主的只读列表供停用时恢复。
            new Target(menuPage.getMethod("getEntries"), new MethodHook() {
                public void before(MethodHookParam call) {
                    if (!active || call.isOriginalSkipped()) return;
                    Object page = call.getThisObject();
                    synchronized (pages) {
                        if (!active || pages.containsKey(page)) return;
                        List<?> entries;
                        try { entries = (List<?>)menuEntries.get(page); }
                        catch (IllegalAccessException failure) { Plugin.note("menu: read failed"); return; }
                        if (entries == null || entries.size() < 3
                                || !(entries.getFirst() instanceof MenuEntry.Action edit)
                                || !(entries.get(1) instanceof MenuEntry.Divider)
                                || !(entries.get(2) instanceof MenuEntry.Action)) return;
                        Object item = capturedItem(edit.getOnClick(), playlist);
                        if (!(item instanceof Playlist selected)) return;
                        String id = selected.getId();
                        var extra = PopupMenuScopeKt.buildMenuEntries(scope -> {
                            scope.divider();
                            scope.item((c, flags) -> label("导出 TXT", c), () -> {
                                if (active) export.accept(id);
                                return Unit.INSTANCE;
                            }, Modifier.Companion, (c, flags) -> drawIcon(false,c), null, true, true);
                            scope.item((c, flags) -> label("从 TXT 添加歌曲", c), () -> {
                                if (active) add.accept(id);
                                return Unit.INSTANCE;
                            }, Modifier.Companion, (c, flags) -> drawIcon(true,c), null, true, true);
                            return Unit.INSTANCE;
                        });
                        var result = new ArrayList<MenuEntry>();
                        result.add(edit);
                        result.addAll(extra);
                        for (int i = 1; i < entries.size(); i++) result.add((MenuEntry)entries.get(i));
                        var displayed = List.copyOf(result);
                        try {
                            menuEntries.set(page, displayed);
                            pages.put(page, new SavedMenu(entries, displayed));
                            Plugin.note("menu: attached");
                        } catch (IllegalAccessException | IllegalArgumentException failure) {
                            Plugin.note("menu: attach failed");
                        }
                    }
                }
                public void after(MethodHookParam call) {
                    if (!active) return;
                    synchronized (pages) {
                        var saved = pages.get(call.getThisObject());
                        if (saved != null)
                            Plugin.note(call.getResult() == saved.displayed() ? "menu: visible entries" : "menu: stale entries");
                    }
                }
            })
        );
    }

    Function1<PopupMenuScope,Unit> importItems(Runnable create, Runnable load) {
        return scope -> {
            scope.item((c,f) -> label("新建歌单",c), () -> choose(create), Modifier.Companion,
                    (c,f) -> icon(AddKt.getAdd(Icons.Outlined.INSTANCE),c), null,true,true);
            scope.divider();
            scope.item((c,f) -> label("导入歌单",c), () -> choose(load), Modifier.Companion,
                    (c,f) -> icon(FileDownloadKt.getFileDownload(Icons.Outlined.INSTANCE),c), null,true,true);
            return Unit.INSTANCE;
        };
    }

    private Unit choose(Runnable action) {
        if (active) action.run();
        return Unit.INSTANCE;
    }

    private Unit drawIcon(boolean add, Composer composer) {
        PlayerTheme.observe(composer.getCurrentCompositionLocalMap());
        var vector = add ? PlaylistAddKt.getPlaylistAdd(Icons.Outlined.INSTANCE)
                : FileDownloadKt.getFileDownload(Icons.Outlined.INSTANCE);
        return icon(vector,composer);
    }

    private Unit icon(ImageVector vector, Composer composer) {
        var modifier = invoke(size,null,Modifier.Companion,16f);
        invoke(icon,null,vector,null,modifier,0L,composer,48,8);
        return Unit.INSTANCE;
    }

    private static Object capturedItem(Object callback, Method getter) {
        if (callback == null) return null;
        for (var field : callback.getClass().getDeclaredFields()) {
            if (field.getType() != getter.getDeclaringClass() || !field.trySetAccessible()) continue;
            try {
                Object item = field.get(callback);
                return item == null ? null : getter.invoke(item);
            } catch (ReflectiveOperationException e) {
                return null;
            }
        }
        return null;
    }

    private static Object invoke(Method method, Object receiver, Object... args) {
        try {
            return method.invoke(receiver, args);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("侧栏组件调用失败", e);
        }
    }

    private Unit label(String title, Composer composer) {
        // 与宿主同款 Salt Text，除文字外均使用 Compose 的默认值掩码。
        invoke(text, null, title, null, 0L, 0L, null, null, null, 0L, null, null,
                0L, 0, false, 0, 0, null, null, composer, 6, 0, 131070);
        return Unit.INSTANCE;
    }

    List<Target> targets() { return targets; }
    void close() {
        active = false;
        popup.dismiss();
        synchronized (pages) {
            pages.forEach((page, saved) -> {
                try {
                    if (menuEntries.get(page) == saved.displayed()) menuEntries.set(page, saved.original());
                } catch (IllegalAccessException failure) { Plugin.note("menu: restore failed"); }
            });
            pages.clear();
        }
    }
}
