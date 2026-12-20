package salt.txt;

import java.awt.*;
import java.awt.datatransfer.StringSelection;
import java.awt.event.*;
import java.awt.geom.RoundRectangle2D;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.event.PopupMenuEvent;
import javax.swing.event.PopupMenuListener;
import static salt.txt.SaltControls.*;
import static salt.txt.SaltControls.Tone.*;
import salt.txt.SaltControls.Button;

/** 导入歌单时对未精确命中但存在相似歌曲的条目进行确认。跟随播放器外观并支持多语言字体回退。 */
final class SimilarDialog extends JDialog {
    private static final int DIALOG_WIDTH = 860;
    private static final int COL_TXT = 290;
    private static final int COL_OP = 136;

    private final List<PlaylistText.Suggestion> suggestions;
    private final int[] chosenIndex;
    private final boolean[] accepted;
    private final List<RowUI> rows = new ArrayList<>();
    private final JLabel status = note("");
    private final Button confirm = button("全部跳过并继续", null);
    private final Button cancel = button("取消", this::closeDialog);
    private final Button close = iconButton(Glyph.CLOSE, "关闭", this::closeDialog);
    private final Button acceptAllBtn = button("全部同意", this::acceptAll);
    private final Button rejectAllBtn = button("全部不同意", this::rejectAll);
    private final JPanel listBody;
    private final JPanel headerRow;
    private AutoCloseable themeWatch;
    private boolean translucent;
    private boolean confirmed;

    private final class RowUI {
        final PlaylistText.Suggestion suggestion;
        final Button agree;
        final Button disagree;
        final JPanel candidateSlot;
        final JLabel singleTitle;
        final JLabel singleSub;
        final Button picker;
        final JLabel pickerSub;

        RowUI(int idx, PlaylistText.Suggestion suggestion) {
            this.suggestion = suggestion;
            agree = button("同意", () -> setAccepted(idx, true));
            disagree = button("不同意", () -> setAccepted(idx, false));
            agree.setFont(SMALL);
            disagree.setFont(SMALL);
            agree.setBorder(new EmptyBorder(0, 6, 0, 6));
            disagree.setBorder(new EmptyBorder(0, 6, 0, 6));
            agree.setPreferredSize(new Dimension(64, 30));
            disagree.setPreferredSize(new Dimension(64, 30));

            candidateSlot = tipPanel(new BorderLayout(0, 3));

            if (suggestion.candidates().size() == 1) {
                singleTitle = label("", INK);
                singleTitle.setFont(BODY);
                singleSub = note("");
                singleSub.setFont(SMALL.deriveFont(12f));
                picker = null;
                pickerSub = null;
                candidateSlot.add(singleTitle, BorderLayout.NORTH);
                candidateSlot.add(singleSub, BorderLayout.SOUTH);
            } else {
                singleTitle = null;
                singleSub = null;
                picker = button("", null);
                picker.setFont(SMALL);
                picker.setHorizontalAlignment(SwingConstants.LEFT);
                picker.setBorder(new EmptyBorder(0, 8, 0, 8));
                picker.setPreferredSize(new Dimension(120, 30));
                picker.addActionListener(e -> showCandidateMenu(idx, picker));
                pickerSub = note("");
                pickerSub.setFont(SMALL.deriveFont(12f));
                candidateSlot.add(picker, BorderLayout.NORTH);
                candidateSlot.add(pickerSub, BorderLayout.SOUTH);
            }
            update(idx);
        }

        void update(int idx) {
            boolean on = accepted[idx];
            agree.setSelected(on);
            disagree.setSelected(!on);
            PlaylistText.Track track = suggestion.candidates().get(chosenIndex[idx]);
            String display = formatTrack(track);
            String file = fileNameOnly(track.path());
            String fullTip = trackTooltip(track);
            candidateSlot.setToolTipText(fullTip);
            if (singleTitle != null) {
                singleTitle.setText(display);
                singleTitle.setToolTipText(fullTip);
                singleSub.setText(file.isEmpty() ? (track.path() == null ? "" : track.path()) : file);
                singleSub.setToolTipText(fullTip);
            } else {
                String countTag = "  ▾  " + (chosenIndex[idx] + 1) + "/" + suggestion.candidates().size();
                picker.setText(trimMiddle(display, 34) + countTag);
                picker.setToolTipText(fullTip);
                pickerSub.setText("共 " + suggestion.candidates().size() + " 首相似 · " + file);
                pickerSub.setToolTipText(fullTip);
            }
        }
    }

    SimilarDialog(Window owner, List<PlaylistText.Suggestion> suggestions) {
        super(owner, "相似歌曲确认", ModalityType.APPLICATION_MODAL);
        this.suggestions = List.copyOf(suggestions);
        this.chosenIndex = new int[this.suggestions.size()];
        this.accepted = new boolean[this.suggestions.size()];

        setUndecorated(true);
        setResizable(false);
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);

        var main = new JPanel(new BorderLayout(0, 14)) {
            @Override protected void paintComponent(Graphics g) {
                var t = SaltAppearance.current();
                var bg = t.background();
                var fill = translucent ? t.surface(bg) : bg;
                rect(g, this, fill, t.line(), t.radius());
            }
        };
        main.setBorder(new EmptyBorder(18, 22, 18, 22));
        main.setOpaque(false);

        // 顶栏（支持拖动）
        var top = panel(6);
        var heading = label("相似歌曲确认", INK);
        heading.setFont(BODY.deriveFont(Font.BOLD, 19f));
        heading.setIcon(icon(Glyph.SONGS, 23, ACCENT));
        heading.setIconTextGap(10);
        top.add(heading);
        top.add(close, BorderLayout.EAST);
        var drag = new MouseAdapter() {
            Point offset;
            public void mousePressed(MouseEvent e) {
                if (SwingUtilities.isLeftMouseButton(e))
                    offset = SwingUtilities.convertPoint(e.getComponent(), e.getPoint(), SimilarDialog.this);
            }
            public void mouseDragged(MouseEvent e) {
                if (offset != null) setLocation(e.getXOnScreen() - offset.x, e.getYOnScreen() - offset.y);
            }
            public void mouseReleased(MouseEvent e) { offset = null; }
        };
        for (var c : List.of(top, heading, main)) {
            c.addMouseListener(drag);
            c.addMouseMotionListener(drag);
        }

        // 工具栏：提示 + 一键全选
        var toolbar = panel(10);
        var desc = note("未精确匹配，发现 " + this.suggestions.size() + " 条相似歌曲（右键歌曲可打开所在位置）");
        toolbar.add(desc, BorderLayout.WEST);
        acceptAllBtn.setFont(SMALL);
        rejectAllBtn.setFont(SMALL);
        acceptAllBtn.setPreferredSize(new Dimension(88, 30));
        rejectAllBtn.setPreferredSize(new Dimension(96, 30));
        var quick = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        quick.setOpaque(false);
        quick.add(acceptAllBtn);
        quick.add(rejectAllBtn);
        toolbar.add(quick, BorderLayout.EAST);

        var north = panel(12);
        north.add(top, BorderLayout.NORTH);
        north.add(toolbar, BorderLayout.SOUTH);
        main.add(north, BorderLayout.NORTH);

        // 列表卡片（表头 + 可滚动行）
        var tableCard = card(0, 0);
        headerRow = makeRowPanel(true);
        var h1 = label("TXT 歌曲", MUTED);
        var h2 = label("识别到的歌曲", MUTED);
        var h3 = label("操作", MUTED);
        h1.setFont(SMALL.deriveFont(Font.BOLD, 12.5f));
        h2.setFont(SMALL.deriveFont(Font.BOLD, 12.5f));
        h3.setFont(SMALL.deriveFont(Font.BOLD, 12.5f));
        h3.setHorizontalAlignment(SwingConstants.CENTER);
        h1.setPreferredSize(new Dimension(COL_TXT, 24));
        h3.setPreferredSize(new Dimension(COL_OP, 24));
        headerRow.add(h1, BorderLayout.WEST);
        headerRow.add(h2, BorderLayout.CENTER);
        headerRow.add(h3, BorderLayout.EAST);
        tableCard.add(headerRow, BorderLayout.NORTH);

        listBody = new JPanel();
        listBody.setLayout(new BoxLayout(listBody, BoxLayout.Y_AXIS));
        background(listBody, CARD);
        listBody.setOpaque(true);

        for (int i = 0; i < this.suggestions.size(); i++) {
            int rowIdx = i;
            var s = this.suggestions.get(i);
            var row = makeRowPanel(false);
            row.setPreferredSize(new Dimension(DIALOG_WIDTH - 48, s.candidates().size() > 1 ? 72 : 64));
            row.setMaximumSize(new Dimension(Integer.MAX_VALUE, s.candidates().size() > 1 ? 72 : 64));

            // 列 1：TXT 歌曲（如果是文件路径则主行显示文件名/歌名，目录放在次行方便核对）
            var left = tipPanel(new BorderLayout(0, 3));
            left.setPreferredSize(new Dimension(COL_TXT, 44));
            String qTitle = formatQueryTitle(s.query());
            String qDir = formatQueryDir(s.query());
            String qTip = queryTooltip(s.query());
            left.setToolTipText(qTip);
            var queryLbl = label(qTitle, INK);
            queryLbl.setToolTipText(qTip);
            String meta = "第 " + s.line() + " 行 · " + s.reason() + (qDir.isEmpty() ? "" : " · " + qDir);
            var reasonLbl = note(meta);
            reasonLbl.setFont(SMALL.deriveFont(12f));
            reasonLbl.setToolTipText(qTip);
            left.add(queryLbl, BorderLayout.NORTH);
            left.add(reasonLbl, BorderLayout.SOUTH);

            // 列 2：识别到的歌曲
            var ui = new RowUI(i, s);
            rows.add(ui);

            // 列 3：操作（同意 / 不同意）
            var right = new JPanel(new GridBagLayout());
            right.setOpaque(false);
            right.setPreferredSize(new Dimension(COL_OP, 42));
            var pair = new JPanel(new GridLayout(1, 2, 6, 0));
            pair.setOpaque(false);
            pair.add(ui.agree);
            pair.add(ui.disagree);
            right.add(pair);

            row.add(left, BorderLayout.WEST);
            row.add(ui.candidateSlot, BorderLayout.CENTER);
            row.add(right, BorderLayout.EAST);

            // 右键打开音乐所在位置 / 复制文件路径
            MouseAdapter context = new MouseAdapter() {
                private void maybePopup(MouseEvent e) {
                    if (e.isPopupTrigger()) {
                        showContextMenu(rowIdx, e.getComponent(), e.getX(), e.getY());
                    }
                }
                @Override public void mousePressed(MouseEvent e) { maybePopup(e); }
                @Override public void mouseReleased(MouseEvent e) { maybePopup(e); }
            };
            attachMouse(row, context);
            attachMouse(left, context);
            attachMouse(queryLbl, context);
            attachMouse(reasonLbl, context);
            attachMouse(ui.candidateSlot, context);
            if (ui.singleTitle != null) attachMouse(ui.singleTitle, context);
            if (ui.singleSub != null) attachMouse(ui.singleSub, context);
            if (ui.picker != null) attachMouse(ui.picker, context);
            if (ui.pickerSub != null) attachMouse(ui.pickerSub, context);

            listBody.add(row);
        }

        var scroller = scroll(listBody);
        scroller.getViewport().setOpaque(true);
        tableCard.add(scroller, BorderLayout.CENTER);
        main.add(tableCard, BorderLayout.CENTER);

        // 底部栏
        var footer = panel(10);
        status.setBorder(new EmptyBorder(0, 0, 0, 12));
        footer.add(status, BorderLayout.CENTER);
        var btns = new JPanel(new GridLayout(1, 2, 10, 0));
        btns.setOpaque(false);
        cancel.setPreferredSize(new Dimension(112, 36));
        confirm.setPreferredSize(new Dimension(168, 36));
        confirm.primary = true;
        confirm.addActionListener(e -> {
            confirmed = true;
            dispose();
        });
        btns.add(cancel);
        btns.add(confirm);
        footer.add(btns, BorderLayout.EAST);
        main.add(footer, BorderLayout.SOUTH);

        setContentPane(main);
        getRootPane().registerKeyboardAction(e -> closeDialog(),
                KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
        getRootPane().setDefaultButton(confirm);
        addComponentListener(new ComponentAdapter() {
            @Override public void componentShown(ComponentEvent e) { updateTheme(); }
        });

        updateSummary();
        int rowsHeight = 0;
        for (var s : this.suggestions) rowsHeight += s.candidates().size() > 1 ? 72 : 64;
        int desiredH = Math.min(580, Math.max(340, 240 + rowsHeight));
        var gc = getGraphicsConfiguration();
        Rectangle bounds = gc.getBounds();
        Insets insets = Toolkit.getDefaultToolkit().getScreenInsets(gc);
        int w = Math.min(DIALOG_WIDTH, bounds.width - insets.left - insets.right - 16);
        int h = Math.min(desiredH, bounds.height - insets.top - insets.bottom - 16);
        setSize(w, h);
        updateShape();
        setLocationRelativeTo(owner);
    }

    private static void attachMouse(Component c, MouseListener l) {
        c.addMouseListener(l);
    }

    private static JPanel makeRowPanel(boolean isHeader) {
        var row = new JPanel(new BorderLayout(14, 0)) {
            @Override protected void paintComponent(Graphics g) {
                var t = SaltAppearance.current();
                if (isHeader) {
                    g.setColor(t.field());
                    g.fillRect(0, 0, getWidth(), getHeight());
                }
                g.setColor(t.line());
                g.fillRect(0, getHeight() - 1, getWidth(), 1);
            }
        };
        row.setOpaque(false);
        row.setBorder(isHeader ? new EmptyBorder(9, 14, 9, 14) : new EmptyBorder(10, 14, 10, 14));
        return row;
    }

    private void showCandidateMenu(int rowIdx, Component invoker) {
        var s = suggestions.get(rowIdx);
        var menu = themedPopup();
        for (int i = 0; i < s.candidates().size(); i++) {
            int candIdx = i;
            var track = s.candidates().get(i);
            String title = formatTrack(track);
            String file = fileNameOnly(track.path());
            String label = title + (file.isEmpty() ? "" : "   ·   " + file);
            var item = menuRow(label, candIdx == chosenIndex[rowIdx], () -> {
                selectCandidate(rowIdx, candIdx);
                menu.setVisible(false);
            });
            item.setToolTipText(trackTooltip(track));
            for (var child : item.getComponents()) {
                if (child instanceof JComponent jc) jc.setToolTipText(trackTooltip(track));
            }
            item.addMouseListener(new MouseAdapter() {
                private void maybeReveal(MouseEvent e) {
                    if (e.isPopupTrigger()) {
                        menu.setVisible(false);
                        revealTrack(track);
                    }
                }
                @Override public void mousePressed(MouseEvent e) { maybeReveal(e); }
                @Override public void mouseReleased(MouseEvent e) { maybeReveal(e); }
            });
            menu.add(item);
        }
        menu.show(invoker, 0, invoker.getHeight() + 2);
    }

    private void showContextMenu(int rowIdx, Component invoker, int x, int y) {
        var track = suggestions.get(rowIdx).candidates().get(chosenIndex[rowIdx]);
        var menu = themedPopup();
        menu.add(menuRow("打开音乐所在位置", false, () -> {
            menu.setVisible(false);
            revealTrack(track);
        }));
        menu.add(menuRow("复制文件路径", false, () -> {
            menu.setVisible(false);
            copyPath(track);
        }));
        menu.show(invoker, x, y);
    }

    static JPopupMenu themedPopup() {
        var menu = new JPopupMenu() {
            @Override protected void paintComponent(Graphics g) {
                var t = SaltAppearance.current();
                rect(g, this, t.card(), t.line(), corner(8));
            }
        };
        menu.setOpaque(false);
        menu.setBorder(new EmptyBorder(5, 5, 5, 5));
        menu.addPopupMenuListener(new PopupMenuListener() {
            public void popupMenuWillBecomeVisible(PopupMenuEvent e) {
                var w = SwingUtilities.getWindowAncestor(menu);
                if (w != null && w != menu.getInvoker()) w.setBackground(new Color(0, 0, 0, 0));
            }
            public void popupMenuWillBecomeInvisible(PopupMenuEvent e) {}
            public void popupMenuCanceled(PopupMenuEvent e) {}
        });
        return menu;
    }

    static JPanel menuRow(String text, boolean selected, Runnable run) {
        boolean[] hover = {false};
        var item = new JPanel(new BorderLayout(8, 0)) {
            @Override protected void paintComponent(Graphics g) {
                var t = SaltAppearance.current();
                if (hover[0]) rect(g, this, t.hover(), null, corner(5));
                else if (selected) rect(g, this, t.selected(), null, corner(5));
            }
            @Override public JToolTip createToolTip() { return new ScriptToolTip(); }
        };
        item.setOpaque(false);
        item.setCursor(HAND);
        item.setBorder(new EmptyBorder(7, 10, 7, 12));
        var lbl = label(text, selected ? ACCENT : INK);
        lbl.setFont(SMALL);
        if (selected) lbl.setIcon(icon(Glyph.CHECK, 14, ACCENT));
        item.add(lbl, BorderLayout.CENTER);
        item.addMouseListener(new MouseAdapter() {
            @Override public void mouseEntered(MouseEvent e) { hover[0] = true; item.repaint(); }
            @Override public void mouseExited(MouseEvent e) { hover[0] = false; item.repaint(); }
            @Override public void mouseReleased(MouseEvent e) {
                if (SwingUtilities.isLeftMouseButton(e) && item.contains(e.getPoint())) run.run();
            }
        });
        return item;
    }

    private void revealTrack(PlaylistText.Track track) {
        revealPath(track.path(), msg -> {
            status.setText(msg);
            foreground(status, WARN);
        });
    }

    static void revealPath(String raw, java.util.function.Consumer<String> onError) {
        if (raw == null || raw.isBlank()) {
            onError.accept("该歌曲没有本地文件路径。");
            return;
        }
        Path path;
        try {
            path = Path.of(raw.strip()).toAbsolutePath().normalize();
        } catch (IllegalArgumentException e) {
            onError.accept("无效的文件路径。");
            return;
        }
        CompletableFuture.runAsync(() -> {
            try {
                List<String> cmd = buildRevealCommand(path);
                new ProcessBuilder(cmd).start();
            } catch (IOException | RuntimeException ex) {
                EventQueue.invokeLater(() -> onError.accept("无法打开文件所在位置：" + ex.getClass().getSimpleName()));
            }
        });
    }

    private void copyPath(PlaylistText.Track track) {
        copyPathText(track.path(), ok -> {
            status.setText(ok ? "已复制文件路径" : "无法复制文件路径");
            foreground(status, ok ? ACCENT : WARN);
        });
    }

    static void copyPathText(String raw, java.util.function.Consumer<Boolean> done) {
        if (raw == null || raw.isBlank()) {
            done.accept(false);
            return;
        }
        try {
            Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(raw), null);
            done.accept(true);
        } catch (RuntimeException ex) {
            done.accept(false);
        }
    }

    /** 构造在 Windows 资源管理器中定位文件的命令参数（支持空格与逗号路径）。 */
    static List<String> buildRevealCommand(Path file) {
        Path norm = file.toAbsolutePath().normalize();
        if (Files.exists(norm)) {
            return List.of("explorer.exe", "/select," + norm);
        }
        Path parent = norm.getParent();
        if (parent != null && Files.exists(parent)) {
            return List.of("explorer.exe", parent.toString());
        }
        return List.of("explorer.exe", "/select," + norm);
    }

    private static boolean looksLikePath(String raw) {
        if (raw == null || raw.isBlank()) return false;
        String s = raw.strip();
        if (s.length() >= 2 && s.startsWith("\"") && s.endsWith("\"")) s = s.substring(1, s.length() - 1).strip();
        if (s.startsWith("/") || s.startsWith("\\") || s.startsWith("./") || s.startsWith("../")
                || s.startsWith(".\\") || s.startsWith("..\\")
                || s.regionMatches(true, 0, "file:", 0, 5)
                || s.matches("^[A-Za-z]:[\\\\/].*")) {
            return true;
        }
        int slash = Math.max(s.lastIndexOf('/'), s.lastIndexOf('\\'));
        if (slash >= 0) {
            String tail = s.substring(slash + 1);
            return !SongIndex.stripExtension(tail).equals(tail);
        }
        return false;
    }

    /** 路径型 TXT 条目主行显示文件名（歌名），纯歌名（含 AC/DC 等带斜杠歌名）原样显示。 */
    static String formatQueryTitle(String raw) {
        if (!looksLikePath(raw)) return raw == null ? "" : raw.strip();
        String s = raw.strip();
        if (s.length() >= 2 && s.startsWith("\"") && s.endsWith("\"")) s = s.substring(1, s.length() - 1).strip();
        if (s.regionMatches(true, 0, "file:", 0, 5)) {
            try {
                var p = java.net.URI.create(s.replace(" ", "%20")).getPath();
                if (p != null && !p.isBlank()) s = p;
            } catch (IllegalArgumentException ignored) {}
        }
        int slash = Math.max(s.lastIndexOf('/'), s.lastIndexOf('\\'));
        String tail = slash >= 0 ? s.substring(slash + 1) : s;
        return tail.isEmpty() ? raw.strip() : tail;
    }

    /** 路径型 TXT 条目的父目录，用于次行辅助核对；纯歌名返回空串。 */
    static String formatQueryDir(String raw) {
        if (!looksLikePath(raw)) return "";
        String s = raw.strip();
        if (s.length() >= 2 && s.startsWith("\"") && s.endsWith("\"")) s = s.substring(1, s.length() - 1).strip();
        if (s.regionMatches(true, 0, "file:", 0, 5)) {
            try {
                var p = java.net.URI.create(s.replace(" ", "%20")).getPath();
                if (p != null && !p.isBlank()) s = p;
            } catch (IllegalArgumentException ignored) {}
        }
        int slash = Math.max(s.lastIndexOf('/'), s.lastIndexOf('\\'));
        return slash > 0 ? s.substring(0, slash) : (slash == 0 ? s.substring(0, 1) : "");
    }

    /** 生成 TXT 原文条目的多行悬停提示：路径型先显示完整文件名再显示完整路径。 */
    static String queryTooltip(String raw) {
        if (raw == null || raw.isBlank()) return "";
        String trimmed = raw.strip();
        if (!looksLikePath(trimmed)) return trimmed;
        String file = formatQueryTitle(trimmed);
        return file.equals(trimmed) ? trimmed : file + "\n" + trimmed;
    }

    /** 生成本地曲目的多行悬停提示：完整曲目名、完整文件名与完整路径。 */
    static String trackTooltip(PlaylistText.Track track) {
        if (track == null) return "";
        String title = formatTrack(track);
        String rawPath = track.path() == null ? "" : track.path().strip();
        String file = fileNameOnly(rawPath);
        StringBuilder sb = new StringBuilder(title);
        if (!file.isEmpty() && !file.equals(title)) sb.append('\n').append(file);
        if (!rawPath.isEmpty() && !rawPath.equals(title) && !rawPath.equals(file)) sb.append('\n').append(rawPath);
        return sb.toString();
    }

    static String formatTrack(PlaylistText.Track track) {
        String title = track.title() == null ? "" : track.title().strip();
        String artist = track.artist() == null ? "" : track.artist().strip();
        if (!title.isEmpty() && !artist.isEmpty()) return artist + " - " + title;
        if (!title.isEmpty()) return title;
        String file = fileNameOnly(track.path());
        return file.isEmpty() ? track.id() : SongIndex.stripExtension(file);
    }

    private static String fileNameOnly(String raw) {
        if (raw == null || raw.isBlank()) return "";
        int slash = Math.max(raw.lastIndexOf('/'), raw.lastIndexOf('\\'));
        return slash >= 0 ? raw.substring(slash + 1) : raw;
    }

    private static String trimMiddle(String text, int maxChars) {
        if (text.length() <= maxChars) return text;
        int keep = Math.max(6, (maxChars - 1) / 2);
        return text.substring(0, keep) + "…" + text.substring(text.length() - (maxChars - 1 - keep));
    }

    void setAccepted(int rowIdx, boolean value) {
        accepted[rowIdx] = value;
        rows.get(rowIdx).update(rowIdx);
        updateSummary();
    }

    void selectCandidate(int rowIdx, int candidateIdx) {
        chosenIndex[rowIdx] = candidateIdx;
        // 用户主动切换候选时，默认帮助勾选「同意」方便操作。
        accepted[rowIdx] = true;
        rows.get(rowIdx).update(rowIdx);
        updateSummary();
    }

    void acceptAll() {
        Arrays.fill(accepted, true);
        for (int i = 0; i < rows.size(); i++) rows.get(i).update(i);
        updateSummary();
    }

    void rejectAll() {
        Arrays.fill(accepted, false);
        for (int i = 0; i < rows.size(); i++) rows.get(i).update(i);
        updateSummary();
    }

    private void updateSummary() {
        int yes = 0;
        for (boolean b : accepted) if (b) yes++;
        int no = accepted.length - yes;
        status.setText("已同意 " + yes + " 首  ·  不同意 " + no + " 首");
        foreground(status, yes > 0 ? ACCENT : MUTED);
        confirm.setText(yes > 0 ? "确认使用（" + yes + " 首）" : "全部跳过并继续");
        acceptAllBtn.setSelected(yes == accepted.length && accepted.length > 0);
        rejectAllBtn.setSelected(no == accepted.length && accepted.length > 0);
    }

    boolean isConfirmed() { return confirmed; }

    Map<Integer, PlaylistText.Track> selectedChoices() {
        Map<Integer, PlaylistText.Track> chosen = new LinkedHashMap<>();
        for (int i = 0; i < suggestions.size(); i++) {
            if (accepted[i]) {
                var s = suggestions.get(i);
                chosen.put(s.line(), s.candidates().get(chosenIndex[i]));
            }
        }
        return chosen;
    }

    private void closeDialog() {
        confirmed = false;
        dispose();
    }

    void updateTheme() {
        if (!isDisplayable()) return;
        var t = SaltAppearance.current();
        var device = getGraphicsConfiguration().getDevice();
        boolean perPixel = device.isWindowTranslucencySupported(GraphicsDevice.WindowTranslucency.PERPIXEL_TRANSLUCENT);
        boolean usedPerPixel = false;
        try {
            if (perPixel) {
                setBackground(new Color(0, 0, 0, 0));
                usedPerPixel = true;
            } else {
                setBackground(t.background());
            }
            translucent = usedPerPixel && t.translucent();
        } catch (UnsupportedOperationException | IllegalComponentStateException ex) {
            translucent = false;
            setBackground(t.background());
        }
        getRootPane().setOpaque(false);
        getLayeredPane().setOpaque(false);
        ((JComponent) getContentPane()).setOpaque(false);
        refreshTree(getContentPane());
        headerRow.repaint();
        listBody.repaint();
        updateShape(usedPerPixel);
        if (isShowing()) PlayerBackdrop.update(this, t);
        repaint();
    }

    private void updateShape() {
        var device = getGraphicsConfiguration().getDevice();
        updateShape(device.isWindowTranslucencySupported(GraphicsDevice.WindowTranslucency.PERPIXEL_TRANSLUCENT));
    }

    private void updateShape(boolean perPixel) {
        if (perPixel) {
            if (getShape() != null) setShape(null);
            return;
        }
        var device = getGraphicsConfiguration().getDevice();
        if (!device.isWindowTranslucencySupported(GraphicsDevice.WindowTranslucency.PERPIXEL_TRANSPARENT))
            return;
        int d = Math.max(0, SaltAppearance.current().radius()) * 2;
        setShape(d == 0 ? null : new RoundRectangle2D.Double(0, 0, getWidth(), getHeight(), d, d));
    }

    @Override public void addNotify() {
        super.addNotify();
        if (themeWatch == null) themeWatch = SaltAppearance.watch(this::updateTheme);
    }

    @Override public void removeNotify() {
        if (themeWatch != null) {
            try { themeWatch.close(); }
            catch (Exception e) { System.err.println("[salt.txt] " + e.getClass().getSimpleName()); }
            themeWatch = null;
        }
        super.removeNotify();
    }
}
