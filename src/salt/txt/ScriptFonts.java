package salt.txt;

import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.font.FontRenderContext;
import java.awt.font.TextAttribute;
import java.awt.font.TextLayout;
import java.text.AttributedString;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** 多语言字体回退。优先使用主字体，缺字时按已安装字体链与系统全部字体自动回退。 */
final class ScriptFonts {
    record Run(int start, int end, String family) {}

    private static final String[] PREFERRED = {
        "Microsoft YaHei UI",
        "Malgun Gothic",
        "Yu Gothic UI",
        "Meiryo UI",
        "MS Gothic",
        "Microsoft JhengHei UI",
        "Segoe UI",
        "Arial",
        "Leelawadee UI",
        "Nirmala UI",
        "Ebrima",
        "Myanmar Text",
        "Microsoft Himalaya",
        "Gadugi",
        "Segoe UI Symbol",
        "Segoe UI Emoji",
        "SimSun-ExtB",
        "SimSun-ExtG",
        Font.SANS_SERIF
    };

    private static final String[] INSTALLED;
    private static final List<String> FALLBACKS;
    private static final String PRIMARY;
    private static final ConcurrentHashMap<Integer, String> CODE_POINT_FAMILY = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<String, Font> FONT_CACHE = new ConcurrentHashMap<>();
    private static final List<Font> PROBE_FONTS;
    private static volatile List<Font> allProbeFonts;

    static {
        GraphicsEnvironment ge = GraphicsEnvironment.getLocalGraphicsEnvironment();
        String[] names = ge.getAvailableFontFamilyNames(Locale.ENGLISH);
        Set<String> available = new LinkedHashSet<>();
        for (String name : names) available.add(name);
        INSTALLED = names;

        List<String> chain = new ArrayList<>();
        for (String candidate : PREFERRED) {
            if (Font.SANS_SERIF.equals(candidate) || available.contains(candidate)) {
                if (!chain.contains(candidate)) chain.add(candidate);
            }
        }
        if (chain.isEmpty()) chain.add(Font.SANS_SERIF);
        FALLBACKS = List.copyOf(chain);
        PRIMARY = FALLBACKS.getFirst();

        List<Font> probes = new ArrayList<>(FALLBACKS.size());
        for (String family : FALLBACKS) probes.add(new Font(family, Font.PLAIN, 14));
        PROBE_FONTS = List.copyOf(probes);
    }

    static final Font BODY = primary(Font.PLAIN, 14f);
    static final Font SMALL = primary(Font.PLAIN, 13f);

    private ScriptFonts() {}

    static Font primary(int style, float size) {
        return derive(PRIMARY, style, size);
    }

    private static Font derive(String family, int style, float size) {
        String key = family + "|" + style + "|" + Float.floatToRawIntBits(size);
        return FONT_CACHE.computeIfAbsent(key, k -> new Font(family, style, Math.max(1, Math.round(size))).deriveFont(style, size));
    }

    private static List<Font> allFonts() {
        List<Font> loaded = allProbeFonts;
        if (loaded != null) return loaded;
        synchronized (ScriptFonts.class) {
            if (allProbeFonts == null) {
                Set<String> seen = new LinkedHashSet<>(FALLBACKS);
                List<Font> extras = new ArrayList<>();
                for (String name : INSTALLED) {
                    if (seen.add(name)) extras.add(new Font(name, Font.PLAIN, 14));
                }
                allProbeFonts = List.copyOf(extras);
            }
            return allProbeFonts;
        }
    }

    static String familyFor(int codePoint, Font base) {
        if (codePoint < 0x80 || Character.isISOControl(codePoint) || Character.isWhitespace(codePoint)) {
            return base.getFamily();
        }
        if (base.canDisplay(codePoint)) return base.getFamily();
        String cached = CODE_POINT_FAMILY.get(codePoint);
        if (cached != null) return cached;
        for (Font probe : PROBE_FONTS) {
            if (probe.canDisplay(codePoint)) {
                String family = probe.getFamily();
                CODE_POINT_FAMILY.put(codePoint, family);
                return family;
            }
        }
        for (Font probe : allFonts()) {
            if (probe.canDisplay(codePoint)) {
                String family = probe.getFamily();
                CODE_POINT_FAMILY.put(codePoint, family);
                return family;
            }
        }
        CODE_POINT_FAMILY.put(codePoint, base.getFamily());
        return base.getFamily();
    }

    static Font fontFor(int codePoint, Font base) {
        String family = familyFor(codePoint, base);
        if (family.equals(base.getFamily())) return base;
        return derive(family, base.getStyle(), base.getSize2D());
    }

    static boolean needsFallback(String text, Font base) {
        return text != null && !text.isEmpty() && base.canDisplayUpTo(text) != -1;
    }

    static List<Run> runs(String text, Font base) {
        if (text == null || text.isEmpty()) return List.of();
        List<Run> result = new ArrayList<>();
        int start = 0;
        String current = null;
        int i = 0;
        while (i < text.length()) {
            int cp = text.codePointAt(i);
            int step = Character.charCount(cp);
            String family;
            if (cp < 0x80 || Character.isISOControl(cp) || Character.isWhitespace(cp)) {
                family = current != null ? current : base.getFamily();
            } else {
                family = familyFor(cp, base);
            }
            if (current == null) {
                current = family;
                start = i;
            } else if (!current.equals(family)) {
                result.add(new Run(start, i, current));
                current = family;
                start = i;
            }
            i += step;
        }
        result.add(new Run(start, text.length(), current != null ? current : base.getFamily()));
        return result;
    }

    static AttributedString attributed(String text, Font base) {
        AttributedString attr = new AttributedString(text);
        int style = base.getStyle();
        float size = base.getSize2D();
        for (Run run : runs(text, base)) {
            Font f = run.family().equals(base.getFamily()) ? base : derive(run.family(), style, size);
            attr.addAttribute(TextAttribute.FONT, f, run.start(), run.end());
        }
        return attr;
    }

    static int measure(String text, Font base, FontRenderContext frc) {
        if (text == null || text.isEmpty()) return 0;
        if (!needsFallback(text, base)) {
            return (int) Math.ceil(base.getStringBounds(text, frc).getWidth());
        }
        TextLayout layout = new TextLayout(attributed(text, base).getIterator(), frc);
        return (int) Math.ceil(layout.getAdvance());
    }

    static void draw(Graphics2D g, String text, Font base, float x, float baseline) {
        if (text == null || text.isEmpty()) return;
        if (!needsFallback(text, base)) {
            Font prev = g.getFont();
            g.setFont(base);
            g.drawString(text, x, baseline);
            g.setFont(prev);
            return;
        }
        TextLayout layout = new TextLayout(attributed(text, base).getIterator(), g.getFontRenderContext());
        layout.draw(g, x, baseline);
    }
}
