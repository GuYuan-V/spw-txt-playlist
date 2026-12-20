package salt.txt;

import java.awt.*;
import java.awt.font.FontRenderContext;
import java.awt.image.BufferedImage;
import java.util.List;
import java.util.Objects;
import javax.swing.*;
import javax.swing.text.StyleConstants;
import javax.swing.text.StyledDocument;

/** 验证多语言字体自动回退覆盖韩/日/中/泰/阿/印/西里尔/希腊/越南及常用符号，且所有自定义控件均可渲染。 */
public final class ScriptFontsTest {
    private static int checks;

    private static void ok(boolean cond, String message) {
        if (!cond) throw new AssertionError(message);
        checks++;
    }

    private static void eq(Object expected, Object actual) {
        if (!Objects.equals(expected, actual)) throw new AssertionError(expected + " != " + actual);
        checks++;
    }

    public static void main(String[] args) throws Exception {
        List<String> samples = List.of(
            "晚风 - 海岸线",
            "繁體中文 測試",
            "아이유 - 밤편지",
            "뉴진스 Ditto",
            "夜に駆ける カノン",
            "Привет мир",
            "Ελληνικά",
            "Tiếng Việt",
            "สวัสดี",
            "مرحبا",
            "नमस्ते",
            "♪ ★"
        );
        FontRenderContext frc = new FontRenderContext(null, true, false);
        for (String sample : samples) {
            sample.codePoints().forEach(cp -> {
                if (cp < 0x80 || Character.isWhitespace(cp)) return;
                Font f = ScriptFonts.fontFor(cp, ScriptFonts.BODY);
                ok(f.canDisplay(cp), String.format("无法显示字符 U+%04X (%s), 返回字体 %s",
                        cp, new String(Character.toChars(cp)), f.getFamily()));
            });
            ok(ScriptFonts.measure(sample, ScriptFonts.BODY, frc) > 0, "测量宽度应 > 0: " + sample);
        }

        // 确保韩文与泰文在多语言运行段中被分派了可显示的独立字体。
        String mixed = "아이유 - 밤편지\r\n夜に駆ける\nสวัสดี\n晚风";
        SwingUtilities.invokeAndWait(() -> {
            var area = SaltControls.textArea(true, SaltControls.BODY);
            area.setText(mixed);
            eq("아이유 - 밤편지\n夜に駆ける\nสวัสดี\n晚风", area.getText());
            StyledDocument doc = area.getStyledDocument();
            int koreanIdx = area.getText().indexOf('아');
            String koreanFamily = StyleConstants.getFontFamily(doc.getCharacterElement(koreanIdx).getAttributes());
            ok(new Font(koreanFamily, Font.PLAIN, 14).canDisplay('아'), "TextArea 韩文字体不可显示: " + koreanFamily);
            int thaiIdx = area.getText().indexOf('ส');
            String thaiFamily = StyleConstants.getFontFamily(doc.getCharacterElement(thaiIdx).getAttributes());
            ok(new Font(thaiFamily, Font.PLAIN, 14).canDisplay('ส'), "TextArea 泰文字体不可显示: " + thaiFamily);

            // 确认前景色随主题更新而同步。
            Color darkInk = new Color(0xF4F4F4);
            area.setForeground(darkInk);
            eq(darkInk, doc.getForeground(doc.getCharacterElement(koreanIdx).getAttributes()));

            // 单行 Field：换行压缩为空格，保留多语言字体。
            var field = SaltControls.input("아이유\n밤편지", "输入");
            eq("아이유 밤편지", field.getText());
            StyledDocument fdoc = field.editor.getStyledDocument();
            String fKorean = StyleConstants.getFontFamily(fdoc.getCharacterElement(0).getAttributes());
            ok(new Font(fKorean, Font.PLAIN, 14).canDisplay('아'), "Field 韩文字体不可显示: " + fKorean);

            // 离屏绘制所有多语言控件，确保无异常且确实绘制了像素。
            var holder = new JPanel(new BorderLayout(8, 8));
            holder.setBackground(new Color(0x232323));
            holder.setSize(480, 260);
            var lbl = SaltControls.label("아이유 - 밤편지 · 夜に駆ける · สวัสดี", SaltControls.Tone.INK);
            holder.add(lbl, BorderLayout.NORTH);
            holder.add(area, BorderLayout.CENTER);
            holder.add(field, BorderLayout.SOUTH);
            var list = SaltControls.list(2, i -> i == 0 ? "아이유 - 밤편지" : "뉴진스 - Hype Boy", true);
            ok(list.getFixedCellWidth() > 40, "列表宽度异常: " + list.getFixedCellWidth());
            holder.doLayout();
            var img = new BufferedImage(480, 260, BufferedImage.TYPE_INT_RGB);
            Graphics2D g = img.createGraphics();
            try {
                holder.printAll(g);
                list.setSize(300, 100);
                list.printAll(g);
            } finally {
                g.dispose();
            }
            // 确认左上标题区域确实绘出了非背景像素。
            int nonBg = 0;
            int bg = new Color(0x232323).getRGB();
            for (int y = 0; y < 32; y++) {
                for (int x = 0; x < 300; x++) {
                    if (img.getRGB(x, y) != bg) nonBg++;
                }
            }
            ok(nonBg > 40, "多语言标签未渲染可见像素: " + nonBg);

            // 验证多语言自适应悬停提示（多行 + 长路径折行 + 深浅主题离屏渲染）
            var tip = new SaltControls.ScriptToolTip();
            String tipText = "China-E - 徐梦圆 (Extended Original Festival Mix featuring Very Long Subtitle)\n"
                    + "아이유 - 밤편지 · YOASOBI - 夜に駆ける · สวัสดี\n"
                    + "D:/Music/Collection/SubFolder/China-E - 徐梦圆 (Extended Original Festival Mix featuring Very Long Subtitle).flac";
            tip.setTipText(tipText);
            Dimension tipSize = tip.getPreferredSize();
            ok(tipSize.width > 120 && tipSize.width <= 550, "ToolTip 宽度应自动折行且合理: " + tipSize);
            ok(tipSize.height > 60, "ToolTip 多行高度异常: " + tipSize);
            String out = System.getProperty("preview.dir");
            var dark = SaltAppearance.current();
            var light = new SaltAppearance(new Color(0xF3F3F3), Color.WHITE, new Color(0xFAFAFA),
                    new Color(0xD8D8D8), new Color(0x202020), new Color(0x606060), new Color(0x0067C0),
                    Color.WHITE, new Color(0xEAEAEA), new Color(0xDDDDDD), new Color(0xD9EDFF), 12, false);
            for (var theme : List.of(dark, light)) {
                SaltAppearance.apply(theme);
                tip.setSize(tipSize);
                var tipImg = new BufferedImage(tipSize.width, tipSize.height, BufferedImage.TYPE_INT_RGB);
                Graphics2D tg = tipImg.createGraphics();
                try { tip.printAll(tg); }
                finally { tg.dispose(); }
                if (out != null) {
                    try {
                        javax.imageio.ImageIO.write(tipImg, "png",
                                java.nio.file.Path.of(out, theme == dark ? "tooltip-dark.png" : "tooltip-light.png").toFile());
                    } catch (Exception e) { throw new AssertionError(e); }
                }
            }
            SaltAppearance.apply(dark);
        });
        System.out.println("ScriptFontsTest OK (" + checks + " checks)");
    }
}
