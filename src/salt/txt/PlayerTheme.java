package salt.txt;

import androidx.compose.runtime.*;
import androidx.compose.ui.ImageComposeScene;
import androidx.compose.ui.Modifier;
import androidx.compose.ui.graphics.ColorKt;
import androidx.compose.ui.node.DelegatableNodeKt;
import androidx.compose.ui.node.LayoutNode;
import androidx.compose.ui.unit.DensityKt;
import androidx.compose.ui.unit.LayoutDirection;
import com.moriafly.salt.ui.*;
import com.xuncorp.voxzen.util.AppConfig;
import kotlin.Unit;
import kotlin.jvm.functions.Function2;
import kotlinx.coroutines.Dispatchers;

import javax.swing.Timer;
import java.awt.Color;
import java.awt.EventQueue;
import java.lang.ref.WeakReference;
import java.lang.reflect.Method;

import static salt.txt.SaltAppearance.*;

/** SPW 1.20.0 主题桥。优先读正在显示的 Compose 节点，不访问配置文件或壁纸文件。 */
final class PlayerTheme {
    private static WeakReference<LayoutNode> anchor = new WeakReference<>(null);
    private static Timer timer;
    private static ImageComposeScene fallback;
    private static boolean attempted;
    private PlayerTheme() {}

    private record Locals(CompositionLocal<?> config, CompositionLocal<?> colors, CompositionLocal<?> dims,
                          Method toArgb, Method radius) {
        private static CompositionLocal<?> key(String name) throws ReflectiveOperationException {
            return (CompositionLocal<?>)SaltThemeKt.class.getMethod("access$getLocalSalt"+name+"$p").invoke(null);
        }
        static Locals load() throws ReflectiveOperationException {
            return new Locals(key("Configs"),key("DynamicColors"),key("Dimens"),
                    ColorKt.class.getMethod("toArgb-8_81llA",long.class),
                    SaltDimens.class.getMethod("getDialogCorner-D9Ej5fM"));
        }
        Color color(SaltColors src, String name) throws ReflectiveOperationException {
            long packed = (long)SaltColors.class.getMethod("get"+name+"-0d7_KjU").invoke(src);
            return new Color((int)toArgb.invoke(null,packed),true);
        }
    }
    private static Locals keys;

    static SaltAppearance read(CompositionLocalMap map, String style) throws ReflectiveOperationException {
        if (keys == null) keys = Locals.load();
        boolean dark = ((SaltConfigs)map.get(keys.config)).isDarkTheme();
        var pair = (SaltDynamicColors)map.get(keys.colors);
        var colors = dark ? pair.getDark() : pair.getLight();
        var bg = over(dark ? Color.BLACK : Color.WHITE, keys.color(colors,"Background"));
        var card = over(bg, keys.color(colors,"SubBackground"));
        var ink = over(bg, keys.color(colors,"Text"));
        var accent = over(bg,keys.color(colors,"Highlight"));
        var stroke = over(card,keys.color(colors,"Stroke"));
        int radius = Math.round((float)keys.radius.invoke(map.get(keys.dims)));
        return new SaltAppearance(bg, card, blend(card,dark ? Color.BLACK : Color.WHITE,18),
                stroke, ink, over(bg,keys.color(colors,"SubText")), accent,
                over(accent,keys.color(colors,"OnHighlight")), blend(card,ink,17),
                blend(card,ink,34), blend(card,accent,dark ? 55 : 32),
                Math.clamp(radius,0,30),!"None".equals(style),style);
    }

    static void observe(Object source) {
        if (!Plugin.running() || !(source instanceof Modifier.Node node) || !node.isAttached()) return;
        try {
            LayoutNode layout = DelegatableNodeKt.requireLayoutNode(node);
            anchor = new WeakReference<>(layout);
            if (timer != null) EventQueue.invokeLater(PlayerTheme::refresh);
        } catch (RuntimeException | LinkageError e) { Plugin.note("theme: node unavailable"); }
    }

    static void observe(CompositionLocalMap map) {
        if (!Plugin.running()) return;
        try {
            var config = AppConfig.INSTANCE;
            String style = config.getWallpaperFilePath().isEmpty() ? config.getSpwWindowStyle().name() : "Wallpaper";
            SaltAppearance snapshot = read(map, style);
            if (EventQueue.isDispatchThread()) apply(snapshot);
            else EventQueue.invokeLater(() -> { if (Plugin.running()) apply(snapshot); });
            Plugin.note("theme: SaltTheme");
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            Plugin.note("theme: colors unavailable " + e.getClass().getSimpleName());
        }
    }

    // 快捷键可能先于任何鼠标事件触发，此时用宿主自己的 AppTheme 提供同样的动态配色。
    private static ImageComposeScene scene() throws ReflectiveOperationException {
        Method appTheme = Class.forName("com.xuncorp.voxzen.ui.theme.\u0528")
                .getMethod("\u037f",boolean.class,Function2.class,Composer.class,int.class,int.class);
        Function2<Composer,Integer,Unit> sample = (composer,flags) -> {
            observe(composer.getCurrentCompositionLocalMap());
            return Unit.INSTANCE;
        };
        return new ImageComposeScene(1,1,DensityKt.Density(1f,1f), LayoutDirection.Ltr,
                Dispatchers.getUnconfined(), (composer,flags) -> {
                    try { appTheme.invoke(null,false,sample,composer,48,1); }
                    catch (ReflectiveOperationException e) { throw new IllegalStateException(e); }
                    return Unit.INSTANCE;
                });
    }

    private static void refresh() {
        if (timer == null || !Plugin.running()) return;
        try {
            var node = anchor.get();
            if (node != null && node.isAttached()) {
                closeScene();
                observe(node.getCompositionLocalMap());
                return;
            }
            if (fallback == null && !attempted) {
                attempted = true;
                fallback = scene();
                fallback.render(System.nanoTime()).close();
            } else if (fallback != null && fallback.hasInvalidations()) {
                fallback.render(System.nanoTime()).close();
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            Plugin.note("theme: refresh failed " + e.getClass().getSimpleName());
            closeScene();
            attempted = true;
        }
    }

    static void begin() {
        if (!Plugin.running() || timer != null) return;
        timer = new Timer(320,e -> refresh());
        timer.start();
        refresh();
    }
    private static void closeScene() {
        if (fallback != null) {
            var old = fallback;
            fallback = null;
            attempted = false;
            old.close();
        }
    }
    static void end() {
        if (timer != null) timer.stop();
        timer = null;
        attempted = false;
        closeScene();
    }
    static void reset() {
        end();
        anchor.clear();
    }
}
