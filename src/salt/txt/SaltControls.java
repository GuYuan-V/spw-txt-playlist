package salt.txt;

import java.awt.*;
import java.awt.event.*;
import java.awt.geom.*;
import java.util.function.IntFunction;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.event.*;
import javax.swing.plaf.basic.BasicScrollBarUI;
import javax.swing.text.JTextComponent;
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
    static final Font BODY = new Font("Microsoft YaHei UI", Font.PLAIN, 14);
    static final Font SMALL = BODY.deriveFont(13f);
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
    static JLabel label(String text, Tone color) {
        var l = new JLabel();
        l.putClientProperty("html.disable", true);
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
    static void listen(JTextField field, Runnable update) {
        field.getDocument().addDocumentListener(new DocumentListener() {
            public void changedUpdate(DocumentEvent e) { update.run(); }
            public void removeUpdate(DocumentEvent e) { update.run(); }
            public void insertUpdate(DocumentEvent e) { update.run(); }
        });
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
            var metrics = g.getFontMetrics(getFont());
            var icon = getIcon();
            int gap = icon == null || getText().isEmpty() ? 0 : getIconTextGap();
            int w = metrics.stringWidth(getText()) + (icon == null ? 0 : icon.getIconWidth()) + gap;
            int x = (getWidth() - w)/2;
            if (icon != null) {
                icon.paintIcon(this, g, x, (getHeight() - icon.getIconHeight())/2);
                x += icon.getIconWidth() + gap;
            }
            g.setColor(fg);
            ((Graphics2D)g).setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g.drawString(getText(), x, (getHeight()-metrics.getHeight())/2 + metrics.getAscent());
        }
    }

    static Button button(String text, Runnable run) { return new Button(text, run); }
    static Button iconButton(Glyph glyph, String name, Runnable run) {
        var b = button("", run);
        b.flat = true;
        b.setIcon(icon(glyph,18,INK));
        b.setPreferredSize(new Dimension(32,32));
        b.getAccessibleContext().setAccessibleName(name);
        return b;
    }
    static JTextField input(String value, String hint) {
        var f = new JTextField(value) {
            @Override protected void paintComponent(Graphics g) {
                var t = SaltAppearance.current();
                rect(g, this, isEnabled() ? t.field() : t.background(), hasFocus() ? t.accent() : t.line(), corner(6));
                super.paintComponent(g);
                if (getText().isEmpty() && !hint.isEmpty()) {
                    g.setColor(t.muted());
                    var fm = g.getFontMetrics(getFont());
                    g.drawString(hint, 12, (getHeight()-fm.getHeight())/2 + fm.getAscent());
                }
            }
        };
        f.setOpaque(false);
        f.setBorder(new EmptyBorder(7, 11, 7, 11));
        f.setPreferredSize(new Dimension(80,38));
        f.setFont(BODY);
        foreground(f,INK);
        textColors(f);
        f.getAccessibleContext().setAccessibleName(hint);
        f.addFocusListener(new FocusAdapter() {
            public void focusGained(FocusEvent e) { f.repaint(); }
            public void focusLost(FocusEvent e) { f.repaint(); }
        });
        return f;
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
        });
        list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        list.setFont(BODY);
        background(list, CARD);
        foreground(list, INK);
        list.setFixedCellHeight(pick ? 40 : 34);
        var cell = new JLabel() {
            @Override protected void paintComponent(Graphics g) {
                var t = SaltAppearance.current();
                if (getBackground().equals(t.selected())) rect(g, this, t.selected(), null, corner(5));
                super.paintComponent(g);
            }
        };
        cell.putClientProperty("html.disable",true);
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
        var fm = list.getFontMetrics(BODY);
        int width = 0;
        for (int i=0; i<Math.min(300,count); i++)
            width = Math.max(width, fm.stringWidth(text.apply(i)) + (pick ? 56 : 24));
        list.setFixedCellWidth(width);
        list.addListSelectionListener(e -> {
            var value = list.getSelectedValue();
            if (value != null) list.setFixedCellWidth(Math.max(list.getFixedCellWidth(),
                    fm.stringWidth(value) + (pick ? 56 : 24)));
        });
        return list;
    }
}
