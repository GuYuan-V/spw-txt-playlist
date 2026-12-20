package salt.txt;

import androidx.compose.ui.ImageComposeScene;
import androidx.compose.ui.unit.DensityKt;
import androidx.compose.ui.unit.LayoutDirection;
import com.moriafly.salt.ui.*;
import kotlin.Unit;
import kotlinx.coroutines.Dispatchers;
import java.awt.Color;
import java.util.concurrent.atomic.AtomicReference;

/** 使用播放器自己的 SaltTheme 和 CompositionLocal，独立于用户配置。 */
public final class AppearanceTest {
    static SaltAppearance capture(boolean dark) throws Exception {
        var observed = new AtomicReference<SaltAppearance>();
        var defaults = SaltConfigs.Companion.getClass().getMethod("default$default",
                SaltConfigs.Companion.getClass(),boolean.class,androidx.compose.foundation.Indication.class,
                int.class,Object.class);
        var config = (SaltConfigs)defaults.invoke(null,SaltConfigs.Companion,dark,null,2,null);
        var scene = new ImageComposeScene(1,1,DensityKt.Density(1f,1f),LayoutDirection.Ltr,
                Dispatchers.getUnconfined(),(c,f) -> {
            SaltThemeKt.SaltTheme(config,null,null,null,null,null,null,null,(composer,flags) -> {
                try {
                    var map = composer.getCurrentCompositionLocalMap();
                    var theme = PlayerTheme.read(map,"None");
                    if (theme.translucent() || theme.backdropType()!=1) throw new AssertionError("纯色外观");
                    String[] styles = {"WindowsMica","WindowsAcrylic","WindowsMicaAlt","Wallpaper"};
                    for (int i=0;i<styles.length;i++) {
                        var t = PlayerTheme.read(map,styles[i]);
                        if (!t.translucent() || t.backdropType()!=(i==3 ? 1 : i+2)
                                || t.surface(t.background()).getAlpha()==255)
                            throw new AssertionError(styles[i]);
                    }
                    observed.set(theme);
                } catch (ReflectiveOperationException e) { throw new AssertionError(e); }
                return Unit.INSTANCE;
            },c,0,254);
            return Unit.INSTANCE;
        });
        try { scene.render(System.nanoTime()).close(); }
        finally { scene.close(); }
        if (observed.get() == null) throw new AssertionError("未取得主题");
        return observed.get();
    }

    public static void main(String[] args) throws Exception {
        if (!SaltAppearance.over(Color.BLACK,new Color(255,255,255,128)).equals(new Color(128,128,128)))
            throw new AssertionError("混合");
        if (System.getProperty("skiko.library.path") == null) return;
        var light = capture(false);
        var dark = capture(true);
        if (light.background().getRed() <= light.ink().getRed() ||
                dark.background().getRed() >= dark.ink().getRed() || light.equals(dark))
            throw new AssertionError("明暗色未跟随 SaltTheme");
        System.out.println("AppearanceTest OK: native light / dark / transparent, radius " + dark.radius());
    }
}
