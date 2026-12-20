package salt.txt;

import java.awt.Color;
import java.awt.EventQueue;
import java.util.ArrayList;
import java.util.List;

/** 所有窗口共享最近一次解析的调色板，绘制期间不查询播放器。 */
record SaltAppearance(Color background, Color card, Color field, Color line, Color ink,
                      Color muted, Color accent, Color onAccent, Color hover, Color pressed,
                      Color selected, int radius, boolean translucent, String style) {
    SaltAppearance(Color background, Color card, Color field, Color line, Color ink,
                   Color muted, Color accent, Color onAccent, Color hover, Color pressed,
                   Color selected, int radius, boolean translucent) {
        this(background,card,field,line,ink,muted,accent,onAccent,hover,pressed,selected,
                radius,translucent,translucent ? "WindowsMica" : "None");
    }

    int backdropType() {
        return switch (style) {
            case "WindowsMica" -> 2;
            case "WindowsAcrylic" -> 3;
            case "WindowsMicaAlt" -> 4;
            default -> 1;
        };
    }

    Color surface(Color base) {
        int alpha = switch (style) {
            case "WindowsAcrylic" -> 237;
            case "WindowsMica" -> 244;
            case "WindowsMicaAlt" -> 240;
            case "Wallpaper" -> 232;
            default -> 255;
        };
        return new Color(base.getRed(),base.getGreen(),base.getBlue(),alpha);
    }
    private static final List<Runnable> listeners = new ArrayList<>();
    private static volatile SaltAppearance palette = new SaltAppearance(
            new Color(0x232323), new Color(0x292929), new Color(0x292929), new Color(0x404040),
            new Color(0xf4f4f4), new Color(0xb1b1b1), new Color(0x4cc2ff), new Color(0x121b20),
            new Color(0x393939), new Color(0x454545), new Color(0x25485b), 12, false);

    static SaltAppearance current() { return palette; }

    static void apply(SaltAppearance next) {
        if (!EventQueue.isDispatchThread()) {
            EventQueue.invokeLater(() -> apply(next));
            return;
        }
        if (palette.equals(next)) return;
        palette = next;
        for (Runnable changed : List.copyOf(listeners)) changed.run();
    }

    static AutoCloseable watch(Runnable changed) {
        listeners.add(changed);
        if (listeners.size() == 1) PlayerTheme.begin();
        return () -> {
            listeners.remove(changed);
            if (listeners.isEmpty()) PlayerTheme.end();
        };
    }

    static Color over(Color base, Color layer) {
        return blend(base, layer, layer.getAlpha());
    }

    static Color blend(Color base, Color layer, int alpha) {
        int keep = 255 - alpha;
        return new Color((base.getRed()*keep + layer.getRed()*alpha + 127)/255,
                (base.getGreen()*keep + layer.getGreen()*alpha + 127)/255,
                (base.getBlue()*keep + layer.getBlue()*alpha + 127)/255);
    }
}
