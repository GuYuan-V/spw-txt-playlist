package salt.txt;

import java.awt.*;
import java.awt.datatransfer.DataFlavor;
import java.awt.event.*;
import java.awt.font.FontRenderContext;
import java.awt.geom.*;
import java.util.function.IntFunction;
import javax.accessibility.AccessibleContext;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.event.*;
import javax.swing.plaf.basic.BasicScrollBarUI;
import javax.swing.text.*;
import static salt.txt.SaltControls.Tone.*;

/** 只给模组自己的组件绘制样式。不要更改播放器的 UIManager。 */
final class SaltControls {
    // 保留颜色的用途，避免某些主题下相同的前景色在切换时无法区分。
    enum Tone {
        BG, CARD, INK, MUTED, ACCENT, WARN;
        Color value() {
            var t = SaltAppearance.current();
            return switch (this) {
                case BG -> t.background();
                case CARD -> t.card();
                case INK -> t.ink();
                case MUTED -> t.muted();
                case ACCENT -> readable(t.accent(), t.card(), t.ink());
                case WARN -> readable(new Color(0xFFB199), t.card(), new Color(0xA13824));
            };
        }
    }
    private static final Object FOREGROUND = new Object(), BACKGROUND = new Object();
    static final Font BODY = ScriptFonts.BODY;
    static final Font SMALL = ScriptFonts.SMALL;
    static final Cursor HAND = Cursor.getPredefinedCursor(Cursor.HAND_CURSOR);
    private SaltControls() {}

    private static Color mix(Color a, Color b, int percent) {
        int base = 100-percent;
        return new Color((a.getRed()*base + b.getRed()*percent)/100,
                (a.getGreen()*base + b.getGreen()*percent)/100,
                (a.getBlue()*base + b.getBlue()*percent)/100);
    }
    private static double linear(int n) {
        double s = n/255d;
        return s < .04045 ? s/12.92 : Math.pow((s+.055)/1.055,2.4);
    }
    private static double luminance(Color c) {
        return .2126*linear(c.getRed()) + .7152*linear(c.getGreen()) + .0722*linear(c.getBlue());
    }
    private static Color readable(Color preferred, Color surface, Color fallback) {
        double a = luminance(preferred)+.05, b = luminance(surface)+.05;
        return Math.max(a,b) >= 4.5*Math.min(a,b) ? preferred : fallback;
    }
    static void foreground(JComponent c, Tone role) {
        c.putClientProperty(FOREGROUND,role);
        c.setForeground(role.value());
    }
    static void background(JComponent c, Tone role) {
        c.putClientProperty(BACKGROUND,role);
        c.setBackground(role.value());
    }
    static void textColors(JTextComponent c) {
        var t = SaltAppearance.current();
        c.setCaretColor(t.accent());
        c.setDisabledTextColor(t.muted());
        c.setSelectionColor(t.selected());
        c.setSelectedTextColor(readable(t.ink(),t.selected(),t.onAccent()));
    }
    static void refreshTree(Component component) {
        if (component instanceof JComponent c) {
            if (c.getClientProperty(FOREGROUND) instanceof Tone tone) c.setForeground(tone.value());
            if (c.getClientProperty(BACKGROUND) instanceof Tone tone) c.setBackground(tone.value());
            if (c instanceof JTextComponent text) textColors(text);
        }
        if (component instanceof Container parent)
            for (Component child : parent.getComponents()) refreshTree(child);
    }
    static int corner(int base) {
        return Math.round(base * Math.max(0, SaltAppearance.current().radius()) / 12f);
    }
    static JPanel panel(int gap) {
        var p = new JPanel(new BorderLayout(gap, gap));
        p.setOpaque(false);
        return p;
    }
    static JPanel grid(int rows, int cols, int gap) {
        var p = new JPanel(new GridLayout(rows, cols, gap, gap));
        p.setOpaque(false);
        return p;
    }
    private static FontRenderContext frc(Component c) {
        Graphics g = c.getGraphics();
        if (g instanceof Graphics2D g2) return g2.getFontRenderContext();
        return new FontRenderContext(null, true, false);
    }

    /** 主题自适应、支持多行与自动折行、内置多语言字体回退的悬停提示框。 */
    static final class ScriptToolTip extends JToolTip {
        private static final int MAX_LINE_WIDTH = 520;
        private static final int LINE_GAP = 3;

        ScriptToolTip() {
            setOpaque(true);
            setFont(SMALL);
            setBorder(new EmptyBorder(7, 10, 7, 10));
        }

        private java.util.List<String> wrapLines(String raw, Font font, FontRenderContext frc) {
            if (raw == null || raw.isEmpty()) return java.util.List.of();
            java.util.List<String> out = new java.util.ArrayList<>();
            for (String para : raw.split("\\r?\\n", -1)) {
                if (para.isEmpty()) {
                    out.add("");
                    continue;
                }
                if (ScriptFonts.measure(para, font, frc) <= MAX_LINE_WIDTH) {
                    out.add(para);
                    continue;
                }
                int start = 0;
                int i = 0;
                while (i < para.length()) {
                    int cp = para.codePointAt(i);
                    int next = i + Character.charCount(cp);
                    String slice = para.substring(start, next);
                    if (next > start && i > start && ScriptFonts.measure(slice, font, frc) > MAX_LINE_WIDTH) {
                        out.add(para.substring(start, i));
                        start = i;
                    }
                    i = next;
                }
                if (start < para.length()) out.add(para.substring(start));
            }
            return out;
        }

        @Override public Dimension getPreferredSize() {
            String tip = getTipText();
            if (tip == null || tip.isEmpty()) return new Dimension(0, 0);
            Font font = getFont() != null ? getFont() : SMALL;
            Insets insets = getInsets();
            FontRenderContext ctx = frc(this);
            var lines = wrapLines(tip, font, ctx);
            int maxW = 0;
            for (String line : lines) {
                maxW = Math.max(maxW, ScriptFonts.measure(line, font, ctx));
            }
            int lineH = getFontMetrics(font).getHeight();
            int totalH = lines.size() * lineH + Math.max(0, lines.size() - 1) * LINE_GAP;
            return new Dimension(maxW + insets.left + insets.right + 4, totalH + insets.top + insets.bottom);
        }

        @Override protected void paintComponent(Graphics g) {
            var g2 = SaltControls.paint(g);
            g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            var t = SaltAppearance.current();
            g2.setColor(t.card());
            g2.fillRect(0, 0, getWidth(), getHeight());
            g2.setColor(t.line());
            g2.drawRect(0, 0, getWidth() - 1, getHeight() - 1);
            String tip = getTipText();
            if (tip != null && !tip.isEmpty()) {
                Font font = getFont() != null ? getFont() : SMALL;
                Insets insets = getInsets();
                var fm = g2.getFontMetrics(font);
                int lineH = fm.getHeight();
                var lines = wrapLines(tip, font, g2.getFontRenderContext());
                float y = insets.top + fm.getAscent();
                for (int i = 0; i < lines.size(); i++) {
                    g2.setColor(i == 0 ? t.ink() : t.muted());
                    ScriptFonts.draw(g2, lines.get(i), font, insets.left, y);
                    y += lineH + LINE_GAP;
                }
            }
            g2.dispose();
        }
    }

    static JPanel tipPanel(LayoutManager layout) {
        var p = new JPanel(layout) {
            @Override public JToolTip createToolTip() { return new ScriptToolTip(); }
        };
        p.setOpaque(false);
        return p;
    }

    /** 自动按字符回退字体的标签，解决韩文/日文/泰文等显示为方框的问题。 */
    static class ScriptLabel extends JLabel {
        ScriptLabel() {
            putClientProperty("html.disable", true);
        }
        @Override public JToolTip createToolTip() { return new ScriptToolTip(); }
        @Override public Dimension getPreferredSize() {
            Dimension d = super.getPreferredSize();
            String text = getText();
            Font font = getFont();
            if (text == null || text.isEmpty() || font == null || !ScriptFonts.needsFallback(text, font)) return d;
            Insets insets = getInsets();
            Icon icon = getIcon();
            int iconW = icon == null ? 0 : icon.getIconWidth() + getIconTextGap();
            int textW = ScriptFonts.measure(text, font, frc(this));
            int h = Math.max(d.height, (icon == null ? 0 : icon.getIconHeight()) + insets.top + insets.bottom);
            if (getVerticalTextPosition() == BOTTOM || getVerticalTextPosition() == TOP) {
                int iw = icon == null ? 0 : icon.getIconWidth();
                int ih = icon == null ? 0 : icon.getIconHeight() + getIconTextGap();
                return new Dimension(Math.max(iw, textW) + insets.left + insets.right,
                        Math.max(d.height, ih + getFontMetrics(font).getHeight() + insets.top + insets.bottom));
            }
            return new Dimension(Math.max(d.width, iconW + textW + insets.left + insets.right), h);
        }
        @Override protected void paintComponent(Graphics g) {
            String text = getText();
            Font font = getFont();
            if (text == null || text.isEmpty() || font == null || !ScriptFonts.needsFallback(text, font)) {
                super.paintComponent(g);
                return;
            }
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            if (isOpaque()) {
                g2.setColor(getBackground());
                g2.fillRect(0, 0, getWidth(), getHeight());
            }
            Insets insets = getInsets();
            int availW = getWidth() - insets.left - insets.right;
            int availH = getHeight() - insets.top - insets.bottom;
            Icon icon = getIcon();
            FontMetrics fm = g2.getFontMetrics(font);
            int textW = ScriptFonts.measure(text, font, g2.getFontRenderContext());
            int textH = fm.getHeight();
            int gap = icon == null ? 0 : getIconTextGap();
            int ix = 0, iy = 0;
            float tx, baseline;
            if (icon != null && (getVerticalTextPosition() == BOTTOM || getVerticalTextPosition() == TOP)) {
                int totalH = icon.getIconHeight() + gap + textH;
                int top = insets.top + (availH - totalH) / 2;
                if (getVerticalTextPosition() == BOTTOM) {
                    iy = top;
                    baseline = top + icon.getIconHeight() + gap + fm.getAscent();
                } else {
                    baseline = top + fm.getAscent();
                    iy = top + textH + gap;
                }
                ix = insets.left + (availW - icon.getIconWidth()) / 2;
                tx = insets.left + Math.max(0, (availW - textW) / 2f);
            } else {
                int iconW = icon == null ? 0 : icon.getIconWidth();
                int totalW = iconW + gap + textW;
                int startX = switch (getHorizontalAlignment()) {
                    case CENTER -> insets.left + (availW - totalW) / 2;
                    case RIGHT, TRAILING -> insets.left + availW - totalW;
                    default -> insets.left;
                };
                if (icon != null) {
                    ix = startX;
                    iy = insets.top + (availH - icon.getIconHeight()) / 2;
                    tx = startX + iconW + gap;
                } else {
                    tx = startX;
                }
                baseline = insets.top + (availH - textH) / 2f + fm.getAscent();
            }
            if (icon != null) icon.paintIcon(this, g2, ix, iy);
            g2.setColor(isEnabled() ? getForeground() : SaltAppearance.current().muted());
            ScriptFonts.draw(g2, text, font, tx, baseline);
            g2.dispose();
        }
    }

    /** 自动按字符回退字体的多行/单行纯文本组件，粘贴时强制只取纯文本。 */
    static final class TextArea extends JTextPane {
        private final boolean singleLine;
        private boolean updatingStyle;
        private Font baseFont;

        private static final class WrapKit extends StyledEditorKit {
            @Override public ViewFactory getViewFactory() {
                return elem -> {
                    String kind = elem.getName();
                    if (kind != null) {
                        return switch (kind) {
                            case AbstractDocument.ContentElementName -> new LabelView(elem) {
                                @Override public float getMinimumSpan(int axis) {
                                    return axis == View.X_AXIS ? 0f : super.getMinimumSpan(axis);
                                }
                            };
                            case AbstractDocument.ParagraphElementName -> new ParagraphView(elem);
                            case AbstractDocument.SectionElementName -> new BoxView(elem, View.Y_AXIS);
                            case StyleConstants.ComponentElementName -> new ComponentView(elem);
                            case StyleConstants.IconElementName -> new IconView(elem);
                            default -> new LabelView(elem);
                        };
                    }
                    return new LabelView(elem);
                };
            }
        }

        private final class ScriptDocument extends DefaultStyledDocument {
            @Override public Color getForeground(AttributeSet attr) {
                Color fg = TextArea.this.getForeground();
                return fg != null ? fg : super.getForeground(attr);
            }
            @Override public void insertString(int offs, String str, AttributeSet a) throws BadLocationException {
                if (str == null || str.isEmpty()) return;
                String normalized = str.replace("\r\n", "\n").replace('\r', '\n');
                if (singleLine) normalized = normalized.replace('\n', ' ');
                if (normalized.isEmpty()) return;
                if (updatingStyle) {
                    super.insertString(offs, normalized, a);
                    return;
                }
                Font font = baseFont != null ? baseFont : ScriptFonts.BODY;
                int size = Math.max(1, Math.round(font.getSize2D()));
                boolean bold = font.isBold();
                boolean italic = font.isItalic();
                int pos = offs;
                for (var run : ScriptFonts.runs(normalized, font)) {
                    SimpleAttributeSet attrs = new SimpleAttributeSet();
                    StyleConstants.setFontFamily(attrs, run.family());
                    StyleConstants.setFontSize(attrs, size);
                    StyleConstants.setBold(attrs, bold);
                    StyleConstants.setItalic(attrs, italic);
                    String chunk = normalized.substring(run.start(), run.end());
                    super.insertString(pos, chunk, attrs);
                    pos += chunk.length();
                }
            }
        }

        TextArea(boolean editable, Font font, boolean singleLine) {
            this.singleLine = singleLine;
            this.baseFont = font != null ? font : ScriptFonts.BODY;
            if (!singleLine) setEditorKit(new WrapKit());
            setStyledDocument(new ScriptDocument());
            setEditable(editable);
            setFont(this.baseFont);
            setBorder(null);
            foreground(this, INK);
            background(this, CARD);
            textColors(this);
            putClientProperty("caretAspectRatio", 0.08f);
        }

        @Override public boolean getScrollableTracksViewportWidth() {
            return !singleLine || super.getScrollableTracksViewportWidth();
        }

        @Override public void setFont(Font font) {
            if (font == null) return;
            this.baseFont = font;
            super.setFont(font);
            if (getDocument() instanceof StyledDocument doc) {
                Style def = getStyle(StyleContext.DEFAULT_STYLE);
                if (def != null) {
                    StyleConstants.setFontFamily(def, font.getFamily());
                    StyleConstants.setFontSize(def, Math.max(1, Math.round(font.getSize2D())));
                    StyleConstants.setBold(def, font.isBold());
                    StyleConstants.setItalic(def, font.isItalic());
                }
                if (doc.getLength() > 0 && !updatingStyle) {
                    updatingStyle = true;
                    try {
                        String text = doc.getText(0, doc.getLength());
                        int size = Math.max(1, Math.round(font.getSize2D()));
                        for (var run : ScriptFonts.runs(text, font)) {
                            SimpleAttributeSet attrs = new SimpleAttributeSet();
                            StyleConstants.setFontFamily(attrs, run.family());
                            StyleConstants.setFontSize(attrs, size);
                            StyleConstants.setBold(attrs, font.isBold());
                            StyleConstants.setItalic(attrs, font.isItalic());
                            doc.setCharacterAttributes(run.start(), run.end() - run.start(), attrs, true);
                        }
                    } catch (BadLocationException ignored) {
                    } finally {
                        updatingStyle = false;
                    }
                }
            }
        }

        @Override public void setForeground(Color fg) {
            super.setForeground(fg);
            if (getDocument() instanceof StyledDocument && fg != null) {
                Style def = getStyle(StyleContext.DEFAULT_STYLE);
                if (def != null) StyleConstants.setForeground(def, fg);
            }
            repaint();
        }

        @Override public String getText() {
            Document doc = getDocument();
            try {
                return doc.getText(0, doc.getLength());
            } catch (BadLocationException e) {
                return "";
            }
        }

        @Override public void setText(String t) {
            Document doc = getDocument();
            try {
                doc.remove(0, doc.getLength());
                if (t != null && !t.isEmpty()) doc.insertString(0, t, null);
            } catch (BadLocationException ignored) {}
        }

        @Override public void paste() {
            if (!isEditable() || !isEnabled()) return;
            try {
                var cb = Toolkit.getDefaultToolkit().getSystemClipboard();
                if (cb.isDataFlavorAvailable(DataFlavor.stringFlavor)) {
                    String plain = (String) cb.getData(DataFlavor.stringFlavor);
                    if (plain != null) replaceSelection(plain);
                }
            } catch (Exception ignored) {
                super.paste();
            }
        }
    }

    /** 自动按字符回退字体的单行输入框，保留圆角描边与占位提示。 */
    static final class Field extends JPanel {
        final TextArea editor;
        private final String hint;
        private final JScrollPane scroller;

        Field(String value, String hint) {
            super(new BorderLayout());
            this.hint = hint == null ? "" : hint;
            setOpaque(false);
            setBorder(new EmptyBorder(7, 11, 7, 11));
            setPreferredSize(new Dimension(80, 38));
            editor = new TextArea(true, BODY, true);
            editor.setOpaque(false);
            editor.setMargin(new Insets(0, 0, 0, 0));
            editor.putClientProperty(BACKGROUND, null);
            editor.setBackground(new Color(0, 0, 0, 0));
            editor.setText(value);
            editor.getAccessibleContext().setAccessibleName(this.hint);
            // 单行输入框：Tab 切焦点，Enter 触发默认按钮。
            editor.setFocusTraversalKeys(KeyboardFocusManager.FORWARD_TRAVERSAL_KEYS,
                    KeyboardFocusManager.getCurrentKeyboardFocusManager()
                            .getDefaultFocusTraversalKeys(KeyboardFocusManager.FORWARD_TRAVERSAL_KEYS));
            editor.setFocusTraversalKeys(KeyboardFocusManager.BACKWARD_TRAVERSAL_KEYS,
                    KeyboardFocusManager.getCurrentKeyboardFocusManager()
                            .getDefaultFocusTraversalKeys(KeyboardFocusManager.BACKWARD_TRAVERSAL_KEYS));
            editor.getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "submit-field");
            editor.getActionMap().put("submit-field", new AbstractAction() {
                @Override public void actionPerformed(ActionEvent e) {
                    JRootPane root = SwingUtilities.getRootPane(Field.this);
                    if (root != null && root.getDefaultButton() != null && root.getDefaultButton().isEnabled()) {
                        root.getDefaultButton().doClick();
                    }
                }
            });
            scroller = new JScrollPane(editor,
                    ScrollPaneConstants.VERTICAL_SCROLLBAR_NEVER,
                    ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
            scroller.setBorder(null);
            scroller.setOpaque(false);
            scroller.getViewport().setOpaque(false);
            add(scroller, BorderLayout.CENTER);
            editor.addFocusListener(new FocusAdapter() {
                public void focusGained(FocusEvent e) { repaint(); }
                public void focusLost(FocusEvent e) { repaint(); }
            });
            editor.getDocument().addDocumentListener(new DocumentListener() {
                public void changedUpdate(DocumentEvent e) { repaint(); }
                public void removeUpdate(DocumentEvent e) { repaint(); }
                public void insertUpdate(DocumentEvent e) { repaint(); }
            });
            addMouseListener(new MouseAdapter() {
                public void mousePressed(MouseEvent e) { editor.requestFocusInWindow(); }
            });
        }

        @Override protected void paintComponent(Graphics g) {
            var t = SaltAppearance.current();
            boolean active = editor.isEditable() && isEnabled();
            rect(g, this, active ? t.field() : t.background(), editor.hasFocus() ? t.accent() : t.line(), corner(6));
            super.paintComponent(g);
            if (editor.getText().isEmpty() && !hint.isEmpty()) {
                var g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                g2.setColor(t.muted());
                var fm = g2.getFontMetrics(BODY);
                ScriptFonts.draw(g2, hint, BODY, 12f, (getHeight() - fm.getHeight()) / 2f + fm.getAscent());
                g2.dispose();
            }
        }

        String getText() { return editor.getText(); }
        void setText(String value) { editor.setText(value); }
        boolean isEditable() { return editor.isEditable(); }
        void setEditable(boolean editable) { editor.setEditable(editable); repaint(); }
        void setCaretPosition(int pos) { editor.setCaretPosition(Math.min(Math.max(0, pos), editor.getDocument().getLength())); }
        Document getDocument() { return editor.getDocument(); }
        Color getCaretColor() { return editor.getCaretColor(); }
        Color getSelectionColor() { return editor.getSelectionColor(); }
        @Override public Color getForeground() { return editor == null ? super.getForeground() : editor.getForeground(); }
        @Override public boolean requestFocusInWindow() { return editor.requestFocusInWindow(); }
        @Override public AccessibleContext getAccessibleContext() { return editor.getAccessibleContext(); }
    }

    static JLabel label(String text, Tone color) {
        var l = new ScriptLabel();
        l.setText(text);
        l.setFont(BODY);
        foreground(l,color);
        return l;
    }
    static JLabel note(String text) {
        var l = label(text, MUTED);
        l.setFont(SMALL);
        return l;
    }
    static TextArea textArea(boolean editable, Font font) {
        return new TextArea(editable, font, false);
    }
    static void listen(JTextComponent field, Runnable update) {
        field.getDocument().addDocumentListener(new DocumentListener() {
            public void changedUpdate(DocumentEvent e) { update.run(); }
            public void removeUpdate(DocumentEvent e) { update.run(); }
            public void insertUpdate(DocumentEvent e) { update.run(); }
        });
    }
    static void listen(Field field, Runnable update) {
        listen(field.editor, update);
    }

    static Graphics2D paint(Graphics g) {
        var out = (Graphics2D)g.create();
        out.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        out.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        return out;
    }
    static void rect(Graphics g, JComponent c, Color fill, Color edge, int radius) {
        var out = paint(g);
        var round = new RoundRectangle2D.Float(.5f, .5f, c.getWidth()-1, c.getHeight()-1, radius*2, radius*2);
        out.setColor(fill);
        out.fill(round);
        if (edge != null) {
            out.setColor(edge);
            out.draw(round);
        }
        out.dispose();
    }
    static JPanel card(int gap, int pad) {
        var p = new JPanel(new BorderLayout(gap, gap)) {
            @Override protected void paintComponent(Graphics g) {
                var t = SaltAppearance.current();
                rect(g, this, t.card(), t.line(), corner(8));
            }
        };
        p.setOpaque(false);
        p.setBorder(new EmptyBorder(pad, pad, pad, pad));
        return p;
    }

    enum Glyph { CLOSE, SONGS, FILE, FOLDER, CHECK, PHONE, PC, SAVE, BACK }
    static Icon icon(Glyph glyph, int size, Tone color) {
        return new Icon() {
            public int getIconWidth() { return size; }
            public int getIconHeight() { return size; }
            public void paintIcon(Component c, Graphics g, int x, int y) {
                var a = SaltControls.paint(g);
                a.translate(x,y);
                a.scale(size/24d, size/24d);
                a.setColor(c.isEnabled() ? color.value() : MUTED.value());
                a.setStroke(new BasicStroke(size > 30 ? 1.15f : 1.7f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                switch (glyph) {
                    case CLOSE -> { a.drawLine(5,5,19,19); a.drawLine(5,19,19,5); }
                    case BACK -> { a.drawLine(4,12,20,12); a.drawPolyline(new int[]{11,4,11}, new int[]{5,12,19}, 3); }
                    case SONGS -> {
                        a.drawLine(3,5,18,5); a.drawLine(3,10,11,10); a.drawLine(3,15,8,15);
                        a.drawOval(10,16,6,5); a.drawLine(16,18,16,10); a.drawLine(16,10,21,11);
                    }
                    case FILE -> {
                        var path = new Path2D.Double();
                        path.moveTo(6,2); path.lineTo(14,2); path.lineTo(20,8); path.lineTo(20,20);
                        path.quadTo(20,22,18,22); path.lineTo(6,22); path.quadTo(4,22,4,20);
                        path.lineTo(4,4); path.quadTo(4,2,6,2); a.draw(path);
                        a.drawPolyline(new int[]{14,14,20},new int[]{2,8,8},3);
                        a.drawOval(8,15,4,3); a.drawLine(12,16,12,11); a.drawLine(12,11,15,11);
                    }
                    case FOLDER -> {
                        var path = new Path2D.Double();
                        path.moveTo(4,5); path.lineTo(9,5); path.lineTo(11,7); path.lineTo(20,7);
                        path.quadTo(22,7,22,9); path.lineTo(22,18); path.quadTo(22,20,20,20);
                        path.lineTo(4,20); path.quadTo(2,20,2,18); path.lineTo(2,7);
                        path.quadTo(2,5,4,5); a.draw(path); a.drawLine(2,10,22,10);
                    }
                    case CHECK -> a.drawPolyline(new int[]{4,10,20}, new int[]{12,18,6},3);
                    case PHONE -> { a.drawRoundRect(6,2,12,20,4,4); a.drawLine(11,19,13,19); }
                    case PC -> { a.drawRoundRect(2,4,20,13,3,3); a.drawLine(12,17,12,21); a.drawLine(8,21,16,21); }
                    case SAVE -> {
                        a.drawLine(12,3,12,16); a.drawPolyline(new int[]{7,12,17},new int[]{11,16,11},3);
                        a.drawPolyline(new int[]{3,3,21,21},new int[]{16,21,21,16},4);
                    }
                }
                a.dispose();
            }
        };
    }

    static final class Button extends JButton {
        boolean primary, flat;
        Button(String name, Runnable run) {
            super(name);
            setFont(BODY);
            setBorder(new EmptyBorder(0, 12, 0, 12));
            foreground(this,INK);
            setIconTextGap(7);
            setRolloverEnabled(true);
            setBorderPainted(false);
            setFocusPainted(false);
            setContentAreaFilled(false);
            setOpaque(false);
            setCursor(HAND);
            if (run != null) addActionListener(e -> run.run());
        }
        @Override public JToolTip createToolTip() { return new ScriptToolTip(); }
        @Override public Dimension getPreferredSize() {
            return isPreferredSizeSet() ? super.getPreferredSize() : new Dimension(super.getPreferredSize().width, 36);
        }
        @Override protected void paintComponent(Graphics g) {
            boolean hover = isEnabled() && getModel().isRollover();
            var t = SaltAppearance.current();
            Color fill = flat ? null : t.field();
            Color edge = flat ? null : t.line();
            Color fg = t.ink();
            if (isSelected()) {
                fill = t.selected();
                edge = mix(t.line(),t.accent(),65);
                fg = readable(t.accent(),fill,t.ink());
            }
            if (hover) fill = isSelected() ? mix(t.selected(), t.hover(),30) : t.hover();
            if (primary) {
                fill = hover ? mix(t.accent(),t.onAccent(),7) : t.accent();
                edge = null;
                fg = t.onAccent();
            }
            if (!isEnabled()) { fill = flat ? null : t.field(); edge = null; fg = t.muted(); }
            if (isEnabled() && getModel().isPressed()) fill = primary ? mix(t.accent(),t.onAccent(),14) : t.pressed();
            if (hasFocus()) edge = primary ? t.ink() : t.accent();
            if (fill != null || edge != null) rect(g, this, fill == null ? t.background() : fill, edge, corner(6));
            var g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            var metrics = g2.getFontMetrics(getFont());
            var icon = getIcon();
            int gap = icon == null || getText().isEmpty() ? 0 : getIconTextGap();
            int textW = ScriptFonts.measure(getText(), getFont(), g2.getFontRenderContext());
            int w = textW + (icon == null ? 0 : icon.getIconWidth()) + gap;
            int x = (getWidth() - w)/2;
            if (icon != null) {
                icon.paintIcon(this, g2, x, (getHeight() - icon.getIconHeight())/2);
                x += icon.getIconWidth() + gap;
            }
            g2.setColor(fg);
            ScriptFonts.draw(g2, getText(), getFont(), x, (getHeight()-metrics.getHeight())/2f + metrics.getAscent());
            g2.dispose();
        }
    }

    static Button button(String text, Runnable run) { return new Button(text, run); }

    /** 主题自适应圆角复选框，文字支持多语言字体回退。 */
    static final class CheckBox extends JToggleButton {
        CheckBox(String text, boolean selected) {
            super(text, selected);
            setFont(SMALL);
            setOpaque(false);
            setContentAreaFilled(false);
            setBorderPainted(false);
            setFocusPainted(false);
            setRolloverEnabled(true);
            setCursor(HAND);
            setBorder(new EmptyBorder(2, 2, 2, 2));
            foreground(this, INK);
        }
        @Override public JToolTip createToolTip() { return new ScriptToolTip(); }
        @Override public Dimension getPreferredSize() {
            String text = getText();
            int textW = ScriptFonts.measure(text, getFont(), frc(this));
            int h = Math.max(24, getFontMetrics(getFont()).getHeight() + 6);
            return new Dimension(16 + 8 + textW + 6, h);
        }
        @Override protected void paintComponent(Graphics g) {
            var g2 = SaltControls.paint(g);
            g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            var t = SaltAppearance.current();
            boolean hover = isEnabled() && getModel().isRollover();
            boolean on = isSelected();
            int boxSize = 16;
            int boxY = (getHeight() - boxSize) / 2;
            var box = new RoundRectangle2D.Float(1f, boxY + .5f, boxSize - 1, boxSize - 1, corner(4) * 2f, corner(4) * 2f);
            if (!isEnabled()) {
                g2.setColor(t.field());
                g2.fill(box);
                g2.setColor(t.line());
                g2.draw(box);
            } else if (on) {
                g2.setColor(hover ? mix(t.accent(), t.onAccent(), 10) : t.accent());
                g2.fill(box);
                g2.setColor(t.onAccent());
                g2.setStroke(new BasicStroke(1.9f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g2.drawPolyline(new int[]{4, 7, 13}, new int[]{boxY + 8, boxY + 11, boxY + 5}, 3);
            } else {
                g2.setColor(hover ? t.hover() : t.field());
                g2.fill(box);
                g2.setColor(hasFocus() ? t.accent() : t.line());
                g2.draw(box);
            }
            var fm = g2.getFontMetrics(getFont());
            g2.setColor(isEnabled() ? t.ink() : t.muted());
            ScriptFonts.draw(g2, getText(), getFont(), boxSize + 9f, (getHeight() - fm.getHeight()) / 2f + fm.getAscent());
            g2.dispose();
        }
    }

    static CheckBox checkBox(String text, boolean selected) { return new CheckBox(text, selected); }
    static Button iconButton(Glyph glyph, String name, Runnable run) {
        var b = button("", run);
        b.flat = true;
        b.setIcon(icon(glyph,18,INK));
        b.setPreferredSize(new Dimension(32,32));
        b.getAccessibleContext().setAccessibleName(name);
        return b;
    }
    static Field input(String value, String hint) {
        return new Field(value, hint);
    }
    static JPanel field(String text, JComponent component) {
        var p = panel(8);
        var title = label(text, MUTED);
        title.setPreferredSize(new Dimension(94, 36));
        title.setLabelFor(component);
        p.add(title, BorderLayout.WEST);
        p.add(component);
        return p;
    }

    static JScrollPane scroll(JComponent view) {
        var pane = new JScrollPane(view);
        pane.setBorder(null);
        pane.setOpaque(false);
        background(pane.getViewport(), CARD);
        pane.setCorner(ScrollPaneConstants.LOWER_RIGHT_CORNER, label("",CARD));
        for (var bar : new JScrollBar[]{pane.getVerticalScrollBar(),pane.getHorizontalScrollBar()}) {
            bar.setUI(new BasicScrollBarUI() {
                protected void paintTrack(Graphics g, JComponent c, Rectangle r) {
                    g.setColor(CARD.value());
                    g.fillRect(r.x,r.y,r.width,r.height);
                }
                protected JButton createDecreaseButton(int orientation) {
                    var b = new JButton();
                    b.setPreferredSize(new Dimension(0,0));
                    return b;
                }
                protected JButton createIncreaseButton(int orientation) { return createDecreaseButton(orientation); }
                protected void paintThumb(Graphics g, JComponent c, Rectangle r) {
                    var a = SaltControls.paint(g);
                    var t = SaltAppearance.current();
                    a.setColor(isThumbRollover() ? t.muted() : mix(t.card(), t.muted(), 58));
                    a.fillRoundRect(r.x+2,r.y+2,r.width-4,r.height-4,corner(6),corner(6));
                    a.dispose();
                }
            });
            bar.setPreferredSize(new Dimension(9,9));
            bar.setUnitIncrement(18);
        }
        return pane;
    }

    static JList<String> list(int count, IntFunction<String> text, boolean pick) {
        var list = new JList<>(new AbstractListModel<String>() {
            public int getSize() { return count; }
            public String getElementAt(int index) { return text.apply(index); }
        }) {
            @Override public JToolTip createToolTip() { return new ScriptToolTip(); }
            @Override public String getToolTipText(MouseEvent e) {
                if (e == null) return null;
                int index = locationToIndex(e.getPoint());
                if (index < 0 || index >= getModel().getSize()) return null;
                Rectangle bounds = getCellBounds(index, index);
                if (bounds == null || !bounds.contains(e.getPoint())) return null;
                return getModel().getElementAt(index);
            }
        };
        ToolTipManager.sharedInstance().registerComponent(list);
        list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        list.setFont(BODY);
        background(list, CARD);
        foreground(list, INK);
        list.setFixedCellHeight(pick ? 40 : 34);
        var cell = new ScriptLabel() {
            @Override protected void paintComponent(Graphics g) {
                var t = SaltAppearance.current();
                if (getBackground().equals(t.selected())) rect(g, this, t.selected(), null, corner(5));
                super.paintComponent(g);
            }
        };
        cell.setBorder(new EmptyBorder(0,10,0,10));
        cell.setFont(BODY);
        cell.setIconTextGap(9);
        list.setCellRenderer((box, value, i, selected, focus) -> {
            cell.setText(value);
            var t = SaltAppearance.current();
            cell.setBackground(selected ? t.selected() : t.card());
            cell.setForeground(selected ? readable(t.accent(), t.selected(), t.ink()) : t.ink());
            if (pick) cell.setIcon(icon(selected ? Glyph.CHECK : Glyph.SONGS,18,selected ? ACCENT : MUTED));
            return cell;
        });
        var renderCtx = frc(list);
        int pad = pick ? 56 : 24;
        int width = 0;
        for (int i=0; i<Math.min(300,count); i++)
            width = Math.max(width, ScriptFonts.measure(text.apply(i), BODY, renderCtx) + pad);
        list.setFixedCellWidth(width);
        list.addListSelectionListener(e -> {
            var value = list.getSelectedValue();
            if (value != null) list.setFixedCellWidth(Math.max(list.getFixedCellWidth(),
                    ScriptFonts.measure(value, BODY, frc(list)) + pad));
        });
        return list;
    }
}
