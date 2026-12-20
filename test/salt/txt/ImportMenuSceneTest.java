package salt.txt;

import androidx.compose.runtime.CompositionLocalMap;
import androidx.compose.ui.ImageComposeScene;
import androidx.compose.ui.semantics.SemanticsNode;
import androidx.compose.ui.semantics.SemanticsProperties;
import androidx.compose.ui.unit.DensityKt;
import androidx.compose.ui.unit.LayoutDirection;
import com.moriafly.salt.ui.SaltConfigs;
import com.moriafly.salt.ui.SaltThemeKt;
import kotlin.Unit;
import kotlinx.coroutines.Dispatchers;
import org.jetbrains.skia.EncodedImageFormat;

import java.awt.EventQueue;
import java.awt.Rectangle;
import java.io.ByteArrayInputStream;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import javax.imageio.ImageIO;

/** 仅在 Compose 离屏画布内模拟指针，不接触播放器窗口和用户曲库。 */
public final class ImportMenuSceneTest {
    private static final int WIDTH = 680, HEIGHT = 450;
    private static int checks;
    private final List<String> clicks = new ArrayList<>();
    private final float scale;
    private final Path dir;
    private ImageComposeScene scene;
    private CompositionLocalMap locals;
    private ImportMenu menu;
    private Sidebar sidebar;
    private Method send;
    private byte[] initial;
    private int owners;
    private long time = System.nanoTime();

    private ImportMenuSceneTest(float scale, Path dir) {
        this.scale = scale;
        this.dir = dir;
    }

    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
        checks++;
    }

    private void start() throws Exception {
        var companion = SaltConfigs.Companion.getClass();
        boolean dark = scale > 1f;
        var config = (SaltConfigs) companion.getMethod("default$default", companion, boolean.class,
                androidx.compose.foundation.Indication.class, int.class, Object.class)
                .invoke(null, SaltConfigs.Companion, dark, null, 2, null);
        sidebar = new Sidebar(() -> {}, id -> {}, id -> {});
        menu = new ImportMenu();
        send = Arrays.stream(ImageComposeScene.class.getDeclaredMethods())
                .filter(m -> m.getName().equals("sendPointerEvent-BGSDPeU$default")).findFirst().orElseThrow();
        scene = new ImageComposeScene(WIDTH, HEIGHT, DensityKt.Density(scale,1f), LayoutDirection.Ltr,
                Dispatchers.getUnconfined(), (c,f) -> {
            SaltThemeKt.SaltTheme(config,null,null,null,null,null,null,null,(composer,flags) -> {
                locals = composer.getCurrentCompositionLocalMap();
                return Unit.INSTANCE;
            }, c,0,254); // 保留显式传入的 SaltConfigs，仅其余参数采用默认值。
            return Unit.INSTANCE;
        });
        initial = render();
        owners = scene.getSemanticsOwners().size();
        check(locals != null && !menu.showing(), "菜单初始状态异常");
    }

    private byte[] render() {
        // 连续提供帧时间，让 SPW 原生弹窗动画完成，不依赖真实时钟和 sleep。
        for (int i = 0; i < 20; i++)
            try (var ignored = scene.render(time += 22_000_000L)) {}
        try (var image = scene.render(time += 22_000_000L);
             var data = image.encodeToData(EncodedImageFormat.PNG, 100, 0)) {
            return data.getBytes();
        }
    }

    private static void collect(SemanticsNode node, List<String> result) {
        var text = SemanticsProperties.INSTANCE.getText();
        if (node.getConfig().contains(text))
            node.getConfig().get(text).forEach(s -> result.add(s.getText()));
        node.getChildren().forEach(child -> collect(child, result));
    }

    private Rectangle open(int x, int y, String name) throws Exception {
        menu.show(locals, x, y, sidebar.importItems(() -> clicks.add("create"), () -> clicks.add("load")));
        var png = render();
        Files.write(dir.resolve("import-scene-" + Math.round(scale*100) + "-" + name + ".png"), png);
        check(menu.showing(), "原生菜单没有打开");
        var labels = new ArrayList<String>();
        for (var owner : scene.getSemanticsOwners()) collect(owner.getRootSemanticsNode(), labels);
        check(labels.equals(List.of("新建歌单", "导入歌单")), "菜单条目错误或发生叠加 " + labels);

        // 从实际绘制的不透明像素测量菜单，排除外围半透明阴影。
        var img = ImageIO.read(new ByteArrayInputStream(png));
        var r = new Rectangle();
        for (int j=0; j<HEIGHT; j++) for (int i=0; i<WIDTH; i++) {
            if ((img.getRGB(i,j) >>> 24) < 170) continue;
            if (r.isEmpty()) r.setBounds(i,j,1,1);
            else r.add(i,j);
        }
        check(r.width > 70*scale && r.height > 60*scale, "菜单为空或被裁切 " + r);
        int surface = img.getRGB(r.x + Math.round(8*scale), r.y + r.height/4);
        check(((surface & 255) < 128) == (scale > 1f), "菜单未继承父场景的明暗主题");
        if (x < WIDTH/2 && y < HEIGHT/2) {
            check(Math.abs(x-r.x) < 12*scale && Math.abs(y-r.y) < 12*scale, "菜单锚点错误 " + r);
        } else {
            check(r.x > WIDTH/2 && r.y > HEIGHT/2, "右下角未正确避让 " + r);
        }
        return r;
    }

    private void click(int x, int y) throws Exception {
        long xy = ((long)Float.floatToRawIntBits(x) << 32) | (Float.floatToRawIntBits(y)&0xffffffffL);
        // Compose PointerEventType 的 Move、Press、Release，使用默认鼠标设备。
        for (int event : new int[]{3,1,2}) {
            send.invoke(null,scene,event,xy,0L,0L,0,null,null,null,null,508,null);
            try (var ignored = scene.render(time += 16_000_000L)) {}
        }
    }

    private void verifyClosed(List<String> expected) {
        var finalImage = render();
        check(!menu.showing(), "关闭后菜单仍然存在");
        check(clicks.equals(expected), "点击触发错误 " + clicks);
        check(scene.getSemanticsOwners().size() == owners, "关闭后仍有残留图层");
        check(Arrays.equals(initial, finalImage), "关闭后没有恢复原始画面");
    }

    private interface Task { void run() throws Exception; }
    private static void edt(Task work) throws Exception {
        EventQueue.invokeAndWait(() -> {
            try { work.run(); }
            catch (Exception e) { throw new AssertionError(e); }
        });
    }

    private void exercise() throws Exception {
        try {
            edt(this::start);
            edt(() -> {
                var bounds = open(180,118,"first");
                click(bounds.x+bounds.width/2,bounds.y+bounds.height*3/4);
            });
            // 关闭回调通过 invokeLater 调度，在下一次 EDT 任务再检查。
            edt(() -> verifyClosed(List.of("load")));
            edt(() -> {
                var bounds = open(WIDTH-3,HEIGHT-2,"edge");
                click(bounds.x+bounds.width/2,bounds.y+bounds.height/4);
            });
            edt(() -> verifyClosed(List.of("load","create")));
            edt(() -> {
                open(72,82,"outside");
                click(15,15);
            });
            edt(() -> verifyClosed(List.of("load","create")));
            // 上一个菜单关闭通知仍在 EDT 队列中时再次右键，旧通知不能关掉新菜单。
            edt(() -> {
                open(96,50,"old");
                click(15,15);
                open(210,132,"replacement");
            });
            edt(() -> {
                check(menu.showing(), "旧关闭回调误关新菜单");
                menu.dismiss();
            });
            edt(() -> verifyClosed(List.of("load","create")));
        } finally {
            edt(() -> {
                if (menu != null) menu.dismiss();
                if (sidebar != null) sidebar.close();
                if (scene != null) scene.close();
            });
        }
    }

    public static void main(String[] args) throws Exception {
        var dir = System.getProperty("preview.dir");
        if (dir == null || System.getProperty("skiko.library.path") == null) {
            System.out.println("ImportMenuSceneTest skipped (use -Render)");
            return;
        }
        for (float scale : new float[]{1f,1.5f})
            new ImportMenuSceneTest(scale, Path.of(dir)).exercise();
        System.out.println("ImportMenuSceneTest OK (" + checks + " checks)");
    }
}
