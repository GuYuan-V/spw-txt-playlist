package salt.txt;

import androidx.compose.ui.input.pointer.*;
import androidx.compose.runtime.MutableState;
import com.moriafly.salt.ui.popup.PopupMenuScope;
import com.moriafly.salt.ui.popup.MenuEntry;
import com.moriafly.salt.ui.popup.PopupMenuScopeKt;
import com.xuncorp.spw.workshop.api.hook.MethodHookParam;
import com.xuncorp.voxzen.data.entity.Playlist;
import com.xuncorp.voxzen.ui.navigation.ScreenRoute;
import kotlin.Unit;
import kotlin.jvm.functions.Function0;

import java.lang.reflect.Method;
import java.lang.invoke.*;
import java.lang.classfile.ClassFile;
import java.lang.classfile.instruction.InvokeDynamicInstruction;
import java.lang.constant.DirectMethodHandleDesc;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;

/** 在独立 JVM 使用 SPW 1.20.0 组件。没有启动播放器，也没有连接播放器数据库。 */
public final class SidebarTest {
    private static int checks;

    private static void check(boolean condition, String name) {
        if (!condition) throw new AssertionError(name);
        checks++;
    }

    private static final class Call extends MethodHookParam {
        final Sidebar.Target target;
        final Object[] args;
        Throwable failure;
        boolean skipped;
        Object result, receiver;

        Call(Sidebar.Target target, Object... args) {
            this.target = target;
            this.args = args;
            check(args.length == getMethod().getParameterCount(), "宿主参数数量");
        }

        void before() { target.callback().before(this); }
        void after() { target.callback().after(this); }
        public Method getMethod() { return target.method(); }
        public Object getThisObject() { return receiver; }
        public Object[] getArgs() { return args; }
        public Object getResult() { return result; }
        public Throwable getThrowable() { return failure; }
        public boolean isOriginalSkipped() { return skipped; }
        public void setResult(Object result) { throw new AssertionError("SPW 1.20.0 不会写回替换值"); }
        public void setThrowable(Throwable error) { throw new AssertionError(error); }
        public Object invokeOriginal() {
            try {
                Method m = getMethod();
                m.setAccessible(true);
                return m.invoke(receiver, args);
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        }
    }


    // 从实际 SPW 侧栏调用点读取 LambdaMetafactory 描述，重建真实捕获形式。
    @SuppressWarnings("unchecked")
    private static Function0<Unit> callback(Object entity, Class<?> entityType) throws Exception {
        var owner = Class.forName("androidx.compose.ui.\u09dd");
        var itemType = Class.forName("androidx.compose.ui.\u02ad$" + (entityType == Playlist.class ? "\u0529" : "\u052a"));
        Object item = itemType.getConstructor(entityType).newInstance(entity);
        var lookup = MethodHandles.privateLookupIn(owner, MethodHandles.lookup());
        try (var in = owner.getResourceAsStream("/" + owner.getName().replace('.','/') + ".class")) {
            var model = ClassFile.of().parse(in.readAllBytes());
            for (var caller : model.methods()) {
                if (caller.code().isEmpty()) continue;
                for (var op : caller.code().get().elementList()) {
                    if (!(op instanceof InvokeDynamicInstruction d)
                            || !d.type().stringValue().endsWith(")Lkotlin/jvm/functions/Function0;")
                            || !d.type().stringValue().startsWith("(Lcom/xuncorp/voxzen/ui/navigation/Navigator;")
                            || !d.type().stringValue().contains(itemType.descriptorString())) continue;
                    var desc = (DirectMethodHandleDesc) d.bootstrapArgs().get(1);
                    if (!desc.invocationType().returnType().descriptorString().equals(Unit.class.descriptorString())) continue;
                    try {
                        var type = d.typeSymbol().resolveConstantDesc(lookup);
                        var site = LambdaMetafactory.metafactory(lookup,"invoke",type,MethodType.methodType(Object.class),
                                desc.resolveConstantDesc(lookup),MethodType.methodType(Unit.class));
                        Object[] args = new Object[type.parameterCount()];
                        args[1] = item;
                        return (Function0<Unit>) site.getTarget().invokeWithArguments(args);
                    } catch (Throwable error) { throw new AssertionError(error); }
                }
            }
        }
        throw new AssertionError("未找到宿主侧栏回调");
    }

    private static Object node(ScreenRoute route) throws Exception {
        var ctor = Arrays.stream(Class.forName("androidx.compose.foundation.ClickableNode").getDeclaredConstructors())
                .filter(c -> c.getParameterCount() == 7).findFirst().orElseThrow();
        ctor.setAccessible(true);
        return ctor.newInstance(null,null,true,true,null,null,callback(route, ScreenRoute.class));
    }

    private static void event(Sidebar sidebar, Object node, int type, int button, PointerEventPass pass) throws Exception {
        var ctor = PointerEvent.class.getDeclaredConstructor(List.class,int.class,int.class,int.class,
                Object.class,PointerButton.class);
        ctor.setAccessible(true);
        Object boxed = PointerButton.class.getMethod("box-impl",int.class).invoke(null,button);
        var pointer = ctor.newInstance(List.of(),0,0,type,null,boxed);
        var call = new Call(sidebar.targets().getFirst(),pointer,pass,0L);
        call.receiver = node;
        call.after();
        check(!call.skipped && call.result == null,"不覆盖原始鼠标处理");
    }

    private static Function0<Unit> edit(String id) throws Exception {
        var playlist = new Playlist(id, "同名歌单", 0L, false, "", 0L, 0, 0, false, "", "", new byte[0], new byte[0]);
        return callback(playlist, Playlist.class);
    }

    private static final List<Function0<?>> staleExport = new ArrayList<>();
    private static final List<Runnable> restoreChecks = new ArrayList<>();
    private static Function0<?> menu(Sidebar sidebar, Function0<Unit> edit, boolean active) throws Exception {
        var builder = Class.forName("androidx.compose.ui.\u09dd").getDeclaredMethod("\u037f",
                Function0.class,MutableState.class,PopupMenuScope.class);
        builder.setAccessible(true);
        List<MenuEntry> original = PopupMenuScopeKt.buildMenuEntries(scope -> {
            try { builder.invoke(null,edit,null,scope); }
            catch (ReflectiveOperationException e) { throw new AssertionError(e); }
            return Unit.INSTANCE;
        });
        var target = sidebar.targets().getLast();
        var ctor = target.method().getDeclaringClass().getDeclaredConstructors()[0];
        ctor.setAccessible(true);
        var call = new Call(target);
        call.receiver = ctor.newInstance(List.of(),null,original);
        call.before();
        var menu = (List<?>) call.invokeOriginal();
        call.result = menu;
        call.after();
        check(call.invokeOriginal() == menu,"实际 MenuPage.getEntries 返回列表无需替换返回值");
        check(menu.size() == (active ? 6 : 3), "菜单大小");
        check(menu.getFirst() instanceof MenuEntry.Action action && action.getOnClick() == edit
                && menu.get(menu.size()-2) == original.get(1) && menu.getLast() == original.get(2), "原编辑和删除菜单");
        check(original.size() == 3,"不修改宿主缓存");
        if (!active) return null;
        restoreChecks.add(() -> check(call.invokeOriginal() == original, "停用恢复宿主菜单"));
        call.before();
        call.result = call.invokeOriginal();
        call.after();
        check(call.result == menu,"重复渲染不重复添加");
        check(menu.get(1) instanceof MenuEntry.Divider, "分隔线");
        var add = (MenuEntry.Action)menu.get(3);
        check(add.getEnabled() && add.getLeadingIcon()!=null, "添加功能可用");
        var nav = Class.forName("com.moriafly.salt.ui.popup.MenuNavigation");
        var navCtor = nav.getDeclaredConstructor();
        navCtor.setAccessible(true);
        var navigation = navCtor.newInstance();
        var activate = nav.getDeclaredMethod("activate",target.method().getDeclaringClass(),
                int.class,boolean.class,Function0.class);
        activate.setAccessible(true);
        var closed = new AtomicInteger();
        Function0<Unit> dismiss = () -> { closed.incrementAndGet(); return Unit.INSTANCE; };
        activate.invoke(navigation,call.receiver,3,false,dismiss);
        check(closed.get()==1,"原生点击添加后关闭菜单");
        var export = (MenuEntry.Action) menu.get(2);
        check(export.getEnabled() && export.getText() != null && export.getLeadingIcon()!=null, "导出菜单可点击且提供文本与图标");
        staleExport.add(export.getOnClick());
        NativeMenuRender.page(call.receiver);
        NativeMenuRender.draw("exportMenu", export);
        NativeMenuRender.draw("addMenu", add);
        return () -> {
            try {
                activate.invoke(navigation,call.receiver,2,false,dismiss);
                check(closed.get()==2,"原生点击导出后关闭菜单");
            } catch (ReflectiveOperationException e) { throw new AssertionError(e); }
            return Unit.INSTANCE;
        };
    }

    private static void menuUI(Sidebar sidebar) throws Exception {
        var hits = new ArrayList<String>();
        var entries = PopupMenuScopeKt.buildMenuEntries(sidebar.importItems(
                () -> hits.add("create"), () -> hits.add("import")));
        check(entries.size() == 3 && entries.get(1) instanceof MenuEntry.Divider, "新建菜单两项，中间分隔");
        for (int i : new int[]{0,2}) {
            check(entries.get(i) instanceof MenuEntry.Action item && item.getEnabled()
                    && item.getLeadingIcon() != null && item.getText() != null, "新建菜单图文可点击 " + i);
        }
        var ctor = Class.forName("com.moriafly.salt.ui.popup.MenuPage").getDeclaredConstructors()[0];
        ctor.setAccessible(true);
        var page = ctor.newInstance(List.of(), null, entries);
        NativeMenuRender.importPage(page);
        check(hits.isEmpty(), "构建和显示菜单不执行操作");

        var nav = Class.forName("com.moriafly.salt.ui.popup.MenuNavigation");
        var navCtor = nav.getDeclaredConstructor();
        navCtor.setAccessible(true);
        var activate = nav.getDeclaredMethod("activate", page.getClass(), int.class, boolean.class, Function0.class);
        activate.setAccessible(true);
        var closed = new AtomicInteger();
        Function0<Unit> dismiss = () -> { closed.incrementAndGet(); return Unit.INSTANCE; };
        activate.invoke(navCtor.newInstance(), page, 2, false, dismiss);
        check(hits.equals(List.of("import")), "选择导入只打开导入窗口");
        check(closed.get() == 1, "导入后原生菜单关闭一次");
        activate.invoke(navCtor.newInstance(), page, 0, false, dismiss);
        check(hits.equals(List.of("import","create")), "选择新建只调用播放器原操作");
        check(closed.get() == 2, "新建后原生菜单关闭一次");
    }

    public static void main(String[] args) throws Exception {
        var imports = new AtomicInteger();
        List<String> exported = new ArrayList<>();
        List<String> added = new ArrayList<>();
        var create = node(ScreenRoute.NewPlaylist.INSTANCE);
        var load = node(ScreenRoute.ImportPlaylist.INSTANCE);
        var choices = new ArrayList<Runnable>();
        var sidebar = new Sidebar(imports::incrementAndGet, exported::add, added::add,
                (point, newList, open) -> choices.add(open));
        menuUI(sidebar);
        check(sidebar.targets().size() == 2, "两个目标方法");
        // 与真实 HookRegistrar 相同的方法解析器，只做名称和类型校验，不安装 Hook。
        var resolverType = Class.forName("com.xuncorp.voxzen.workshop.hooks.\u052a");
        var singleton = resolverType.getDeclaredField("\u037f");
        singleton.setAccessible(true);
        var resolve = resolverType.getDeclaredMethod("\u037f",String.class,String.class,List.class);
        resolve.setAccessible(true);
        for (var target : sidebar.targets()) {
            check(!java.lang.reflect.Modifier.isStatic(target.method().getModifiers()), "两个目标均为实例方法");
            var m = target.method();
            var resolved = resolve.invoke(singleton.get(null), m.getDeclaringClass().getName(), m.getName(),
                    Arrays.stream(m.getParameterTypes()).map(Class::getName).toList());
            var method = resolved.getClass().getDeclaredMethod("\u037f");
            method.setAccessible(true);
            check(m.equals(method.invoke(resolved)), "宿主 Hook 方法解析");
        }

        event(sidebar,create,2,0,PointerEventPass.Main);
        event(sidebar,create,1,1,PointerEventPass.Main);
        event(sidebar,create,2,1,PointerEventPass.Initial);
        event(sidebar,create,2,1,PointerEventPass.Final);
        event(sidebar,node(ScreenRoute.Album.INSTANCE),2,1,PointerEventPass.Main);
        check(imports.get() == 0,"左键、按下、非 Main 阶段和无关路由不响应");
        event(sidebar,create,2,1,PointerEventPass.Main);
        event(sidebar,load,2,1,PointerEventPass.Main);
        check(imports.get()==0 && choices.size()==2,"只有右键菜单，尚未导入");
        choices.forEach(Runnable::run);
        check(imports.get() == 2, "选择导入后才打开");

        var a = edit("A");
        var b = edit("B");
        var first = menu(sidebar, a, true);
        var second = menu(sidebar, b, true);
        check(added.equals(List.of("A","B")), "追加目标与右键歌单一致");
        second.invoke();
        first.invoke();
        check(exported.equals(List.of("B", "A")), "交错构建和点击时 ID 必须对应");
        menu(sidebar, () -> Unit.INSTANCE, false);
        check(exported.size()==2,"不修改非歌单菜单");

        sidebar.close();
        restoreChecks.forEach(Runnable::run);
        staleExport.forEach(Function0::invoke);
        choices.getFirst().run();
        event(sidebar,create,2,1,PointerEventPass.Main);
        event(sidebar,load,2,1,PointerEventPass.Main);
        check(imports.get() == 2 && exported.size() == 2 && choices.size()==2, "已创建的菜单及手势在停用后失效");
        menu(sidebar, b, false);
        System.out.println("SidebarTest OK (" + checks + " checks)");
    }
}
