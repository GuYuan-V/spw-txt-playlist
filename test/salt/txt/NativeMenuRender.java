package salt.txt;

import androidx.compose.runtime.Composer;
import androidx.compose.ui.ImageComposeScene;
import androidx.compose.ui.semantics.SemanticsNode;
import androidx.compose.ui.semantics.SemanticsProperties;
import androidx.compose.ui.unit.DensityKt;
import androidx.compose.ui.unit.LayoutDirection;
import com.moriafly.salt.ui.SaltConfigs;
import com.moriafly.salt.ui.SaltThemeKt;
import com.moriafly.salt.ui.popup.MenuEntry;
import kotlin.Unit;
import kotlinx.coroutines.Dispatchers;
import kotlin.jvm.functions.Function2;
import org.jetbrains.skia.EncodedImageFormat;
import java.nio.file.*;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/** 由播放器自带 Compose + Skia 离屏绘制真实菜单项，验证文本、图标参数契约。 */
final class NativeMenuRender {
    static void page(Object page) throws Exception {
        renderPage(page, "menu-page.png", 448, 288, false, new int[]{32,111,175,254}, List.of());
    }

    static void importPage(Object page) throws Exception {
        var labels = List.of("新建歌单", "导入歌单");
        for (boolean dark : new boolean[]{false, true}) {
            renderPage(page, dark ? "menu-dark.png" : "menu.png", 268, 142,
                    dark, new int[]{32,111}, labels);
        }
    }

    private static void renderPage(Object page, String file, int width, int height, boolean dark,
                                   int[] rows, List<String> expectedLabels) throws Exception {
        String dir = System.getProperty("preview.dir");
        if (dir == null || System.getProperty("skiko.library.path") == null) return;
        var companion = SaltConfigs.Companion.getClass();
        var config = (SaltConfigs)companion.getMethod("default$default", companion, boolean.class,
                androidx.compose.foundation.Indication.class, int.class, Object.class)
                .invoke(null, SaltConfigs.Companion, dark, null, 2, null);
        String popup = "com.moriafly.salt.ui.popup.";
        var constructor = Class.forName(popup+"MenuNavigation").getDeclaredConstructor();
        constructor.setAccessible(true);
        var nav = constructor.newInstance();
        var defaults = Class.forName(popup+"PopupMenuDefaults");
        var style = java.util.Arrays.stream(defaults.getDeclaredMethods())
                .filter(m -> m.getName().startsWith("style-")).findFirst().orElseThrow();
        var render = java.util.Arrays.stream(Class.forName(popup+"PopupActionMenuKt").getDeclaredMethods())
                .filter(m -> m.getName().equals("MenuPageContent")).findFirst().orElseThrow();
        render.setAccessible(true);
        // 与 PopupPanel 一样为内容提供背景。仅验证 MenuPageContent，不要求创建桌面弹窗。
        Object surface = Class.forName("androidx.compose.foundation.BackgroundKt")
                .getMethod("background-bw27NRU$default",androidx.compose.ui.Modifier.class,
                        long.class,androidx.compose.ui.graphics.Shape.class,int.class,Object.class)
                .invoke(null,androidx.compose.ui.Modifier.Companion,
                        androidx.compose.ui.graphics.ColorKt.Color(dark ? 0xFF232323 : 0xFFF8F8F8),null,2,null);
        var hits = new AtomicInteger();
        var scene = new ImageComposeScene(width,height,DensityKt.Density(2f,1f),LayoutDirection.Ltr,
                Dispatchers.getUnconfined(), (c,f) -> {
            SaltThemeKt.SaltTheme(config,null,null,null,null,null,null,null,(composer,flags)->{
                try {
                    Object theme = style.invoke(defaults.getField("INSTANCE").get(null),
                            null,0L,0L,0L,0L,composer,0,31);
                    render.invoke(null,page,java.util.List.of(page),nav,true,true,theme,null,
                            (kotlin.jvm.functions.Function0<Unit>) () -> Unit.INSTANCE,
                            surface, composer,0,0);
                    hits.incrementAndGet();
                } catch (ReflectiveOperationException e) { throw new AssertionError(e); }
                return Unit.INSTANCE;
            }, c,0,254);
            return Unit.INSTANCE;
        });
        try (var image = scene.render(System.nanoTime()); var data = image.encodeToData(EncodedImageFormat.PNG,100,0)) {
            if (hits.get() == 0) throw new AssertionError("未渲染菜单");
            var path = Path.of(dir,file);
            Files.write(path,data.getBytes());
            var img = javax.imageio.ImageIO.read(path.toFile());
            // SPW 1.20.0，2x 密度。分别检查每行图标与文字区域，避免仅验证函数曾调用。
            for (int y : rows) {
                checkInk(img,10,52,y,dark);
                checkInk(img,62,width-16,y,dark);
            }
            if (!expectedLabels.isEmpty()) {
                var labels = new ArrayList<String>();
                for (var owner : scene.getSemanticsOwners()) labels(owner.getRootSemanticsNode(), labels);
                if (!labels.equals(expectedLabels)) throw new AssertionError("菜单文案或顺序有误 " + labels);
                if (img.getRGB(width/2,70) == img.getRGB(width/2,65))
                    throw new AssertionError("原生菜单分隔线缺失");
            }
        } finally { scene.close(); }
    }

    private static void labels(SemanticsNode node, List<String> result) {
        var text = SemanticsProperties.INSTANCE.getText();
        var config = node.getConfig();
        if (config.contains(text)) config.get(text).forEach(value -> result.add(value.getText()));
        node.getChildren().forEach(child -> labels(child, result));
    }

    private static void checkInk(java.awt.image.BufferedImage image, int start, int end, int y, boolean dark) {
        int hits = 0;
        for (int row = y-16; row < y+16; row++) {
            for (int x = start; x < end; x++) {
                int rgb = image.getRGB(x,row);
                if ((rgb >>> 24) >= 128 && (dark ? (rgb & 255) > 100 : (rgb & 255) < 200)) hits++;
            }
        }
        if (hits < 20) throw new AssertionError("菜单缺少图标或文字 x=" + start + " y=" + y);
    }

    static void draw(String file, MenuEntry.Action entry) throws Exception {
        String dir = System.getProperty("preview.dir");
        if (dir == null || System.getProperty("skiko.library.path") == null) return;
        render(Path.of(dir, file + "-text.png"), entry.getText());
        render(Path.of(dir, file + "-icon.png"), entry.getLeadingIcon());
    }

    private static void render(Path path, Function2<? super Composer,? super Integer, Unit> view) throws Exception {
        var hits = new AtomicInteger();
        var scene = new ImageComposeScene(300,60, DensityKt.Density(2f,1f),LayoutDirection.Ltr,
                Dispatchers.getUnconfined(), (c,f) -> {
            SaltThemeKt.SaltTheme(null,null,null,null,null,null,null,null,(composer,flags)->{
                hits.incrementAndGet();
                return view.invoke(composer,flags);
            }, c,0,255);
            return Unit.INSTANCE;
        });
        try (var image = scene.render(System.nanoTime()); var data = image.encodeToData(EncodedImageFormat.PNG,100,0)) {
            if (hits.get() == 0) throw new AssertionError("未实际渲染");
            Files.write(path,data.getBytes());
        } finally { scene.close(); }
    }
}
