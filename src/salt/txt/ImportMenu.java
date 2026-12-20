package salt.txt;

import androidx.compose.runtime.*;
import androidx.compose.ui.input.pointer.PointerEvent;
import androidx.compose.ui.input.pointer.PointerInputChange;
import androidx.compose.ui.layout.LayoutCoordinates;
import androidx.compose.ui.node.DelegatableNode;
import androidx.compose.ui.node.DelegatableNodeKt;
import androidx.compose.ui.platform.CompositionLocalsKt;
import androidx.compose.ui.platform.FrameRecomposer;
import androidx.compose.ui.scene.*;
import androidx.compose.ui.unit.IntRect;
import androidx.compose.ui.window.PopupPositionProvider;
import com.moriafly.salt.ui.popup.PopupActionMenuKt;
import com.moriafly.salt.ui.popup.PopupMenuScope;
import com.xuncorp.spw.workshop.api.WorkshopApi;
import kotlin.Unit;
import kotlin.jvm.functions.Function0;
import kotlin.jvm.functions.Function1;

import java.awt.EventQueue;
import java.awt.event.MouseEvent;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.Arrays;
import java.util.function.BooleanSupplier;

/** 在点击节点所属的 Compose 场景内使用 SPW 的原生 PopupActionMenu。 */
final class ImportMenu {
    interface Presenter {
        void show(MouseEvent mouse, Runnable create, Runnable load);
    }

    private ComposeSceneLayer owner;

    void open(DelegatableNode node, PointerEvent event, Function1<PopupMenuScope, Unit> items,
              BooleanSupplier active) {
        try {
            var layout = DelegatableNodeKt.requireLayoutNode(node);
            var coordinates = DelegatableNodeKt.requireLayoutCoordinates(node);
            // Compose 的坐标是窗口物理像素，不能再乘 Windows 缩放比例。
            long local = (Long)PointerInputChange.class.getMethod("getPosition-F1C5BW0")
                    .invoke(event.getChanges().getFirst());
            long point = (Long)LayoutCoordinates.class.getMethod("localToWindow-MK-Hz9U",long.class)
                    .invoke(coordinates, local);
            int x = Math.round(Float.intBitsToFloat((int)(point >> 32)));
            int y = Math.round(Float.intBitsToFloat((int)point));
            EventQueue.invokeLater(() -> {
                if (!active.getAsBoolean() || !layout.isAttached()) return;
                try {
                    show(layout.getCompositionLocalMap(),x,y,items);
                    Plugin.note("route: native menu");
                } catch (ReflectiveOperationException | RuntimeException | LinkageError e) { failed(e); }
            });
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) { failed(e); }
    }

    private static void failed(Throwable e) {
        Plugin.note("native menu failed " + e.getClass().getSimpleName() + " " + e.getStackTrace()[0]);
        WorkshopApi.ui().toast("歌单菜单暂不可用，可按 Ctrl+Alt+I 导入",WorkshopApi.Ui.ToastType.Warning);
    }

    private static CompositionContext parent(ComposeSceneContext context) throws ReflectiveOperationException {
        Class<?> base = Class.forName("androidx.compose.ui.scene.BaseComposeScene");
        if (!base.isInstance(context)) return null; // 桌面独立图层由自己的 mediator 提供组合上下文。
        Method get = base.getDeclaredMethod("getFrameRecomposer");
        get.setAccessible(true);
        return ((FrameRecomposer)get.invoke(context)).getCompositionContext();
    }

    private static PopupPositionProvider position(int x, int y) {
        // Kotlin inline class 在 JVM 中是打包的 long，接口方法名含连字符。
        Class<?> provider = PopupPositionProvider.class;
        return (PopupPositionProvider)Proxy.newProxyInstance(provider.getClassLoader(),new Class[]{provider},
                (proxy,method,args) -> {
                    if (method.getName().startsWith("calculatePosition-")) {
                        long window = (long)args[1], size = (long)args[3];
                        int left = fit(x,(int)(window >> 32),(int)(size >> 32));
                        int top = fit(y,(int)window,(int)size);
                        return ((long)left << 32) | Integer.toUnsignedLong(top);
                    }
                    return switch (method.getName()) {
                        case "hashCode" -> System.identityHashCode(proxy);
                        case "equals" -> proxy == args[0];
                        default -> "PlaylistMenuPosition";
                    };
                });
    }

    private static int fit(int point, int limit, int extent) {
        return Math.clamp(point <= limit-extent ? point : point-extent,0,Math.max(0,limit-extent));
    }

    void show(CompositionLocalMap locals, int x, int y, Function1<PopupMenuScope,Unit> items)
            throws ReflectiveOperationException {
        dismiss();
        var context = locals.get(ComposeSceneContext_skikoKt.getLocalComposeSceneContext());
        var density = locals.get(CompositionLocalsKt.getLocalDensity());
        var direction = locals.get(CompositionLocalsKt.getLocalLayoutDirection());
        var inherited = new CompositionLocalContext((PersistentCompositionLocalMap)locals);
        var parent = parent(context);
        var position = position(x,y);
        var render = Arrays.stream(PopupActionMenuKt.class.getDeclaredMethods())
                .filter(m -> m.getName().equals("PopupActionMenu-XcdEroU") && m.getParameterCount()==13)
                .findFirst().orElseThrow(() -> new NoSuchMethodException("SPW PopupActionMenu"));
        // 非聚焦的挂载点不参与命中。菜单、焦点、键盘和外部点击由播放器处理。
        var layer = context.createLayer(density,direction,false,false);
        owner = layer;
        Function0<Unit> close = () -> {
            // Salt 先发关闭通知再回调菜单项。推迟销毁且不关闭刚打开的下一个菜单。
            EventQueue.invokeLater(() -> { if (owner == layer) dismiss(); });
            return Unit.INSTANCE;
        };
        try {
            layer.setBoundsInWindow(new IntRect(0,0,1,1));
            layer.setCompositionLocalContext(inherited);
            layer.setContent(parent,(outer,flags) -> {
                CompositionLocalKt.CompositionLocalProvider(inherited,(composer,changed) -> {
                    try {
                        // 只传位置、菜单内容与关闭动作，其余参数取宿主当前主题默认值。
                        render.invoke(null,true,close,null,null,0L,null,position,null,null,items,composer,0,444);
                    } catch (ReflectiveOperationException ex) {
                        throw new IllegalStateException("无法绘制歌单菜单",ex);
                    }
                    return Unit.INSTANCE;
                },outer,0);
                return Unit.INSTANCE;
            });
        } catch (RuntimeException | LinkageError e) {
            dismiss();
            throw e;
        }
    }

    boolean showing() { return owner != null; }

    void dismiss() {
        if (!EventQueue.isDispatchThread()) { EventQueue.invokeLater(this::dismiss); return; }
        var old = owner;
        owner = null;
        if (old != null) old.close();
    }
}
