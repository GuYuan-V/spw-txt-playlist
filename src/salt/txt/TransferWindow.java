package salt.txt;

import java.awt.*;
import java.awt.datatransfer.DataFlavor;
import java.awt.event.*;
import java.awt.geom.RoundRectangle2D;
import java.io.File;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.*;
import java.util.function.*;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import static salt.txt.SaltControls.*;
import static salt.txt.SaltControls.Tone.*;
import salt.txt.SaltControls.Button;
import salt.txt.SaltControls.TextArea;

/** 仅在 EDT 更新窗口。曲库读取、文件选择、匹配与写入均放在后台。 */
final class TransferWindow extends JDialog {
    enum Mode { CREATE, ADD, EXPORT }
    private enum ExportMode { MOBILE, PC, NAMES }
    private Mode mode;
    private Playlists.ListInfo targetList;
    private final BooleanSupplier active;
    private final Transfer transfer;
    private final JPanel body = panel(12);
    private final JLabel status = note("");
    private final JLabel heading = label("", INK);
    private final Button cancel = button("取消", this::closeWindow);
    private final JPanel buttons = grid(1,0,12);
    private final Button close = iconButton(Glyph.CLOSE, "关闭", this::closeWindow);
    private final Button action = button("继续", null);
    private Runnable returnToInput;
    private final Button back = iconButton(Glyph.BACK, "返回歌单输入", () -> returnToInput.run());
    private boolean busy;
    private Runnable submit;
    private AutoCloseable themeWatch;
    private boolean translucent;
    private static final int WIDTH = 560;

    TransferWindow(BooleanSupplier active) {
        super(KeyboardFocusManager.getCurrentKeyboardFocusManager().getActiveWindow(),
                "TXT 歌单 · Salt Player", ModalityType.MODELESS);
        this.active = active;
        transfer = new Transfer(active);
        setUndecorated(true);
        setResizable(false);
        setBackground(BG.value());
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        var main = new JPanel(new BorderLayout(0,16)) {
            @Override protected void paintComponent(Graphics g) {
                var t = SaltAppearance.current();
                var bg = t.background();
                var fill = translucent ? t.surface(bg) : bg;
                rect(g, this, fill, t.line(), t.radius());
            }
        };
        main.setBorder(new EmptyBorder(18,22,20,22));
        main.setOpaque(false);
        var top = panel(6);
        back.setVisible(false);
        top.add(back, BorderLayout.WEST);
        heading.setFont(BODY.deriveFont(Font.BOLD, 19f));
        heading.setIconTextGap(10);
        top.add(heading);
        top.add(close, BorderLayout.EAST);
        var drag = new MouseAdapter() {
            Point offset;
            public void mousePressed(MouseEvent e) {
                if (SwingUtilities.isLeftMouseButton(e))
                    offset = SwingUtilities.convertPoint(e.getComponent(), e.getPoint(), TransferWindow.this);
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
        main.add(top, BorderLayout.NORTH);
        main.add(body);
        var footer = panel(10);
        action.primary = true;
        action.addActionListener(e -> {
            if (!busy && submit != null && action.isEnabled()) submit.run();
        });
        buttons.add(cancel);
        buttons.add(action);
        footer.add(buttons, BorderLayout.SOUTH);
        status.setVisible(false);
        footer.add(status);
        main.add(footer, BorderLayout.SOUTH);
        setContentPane(main);
        getRootPane().registerKeyboardAction(e -> closeWindow(),
                KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
        getRootPane().setDefaultButton(action);
        addComponentListener(new ComponentAdapter() {
            @Override public void componentShown(ComponentEvent e) { updateTheme(); }
        });
    }

    // 只刷新当前控件的颜色和窗口外形，保留编辑内容、焦点和列表滚动位置。
    private void updateTheme() {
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
        // 切换 Window 背景透明度时 JDialog 可能将内容面板设回不透明。
        getRootPane().setOpaque(false);
        getLayeredPane().setOpaque(false);
        ((JComponent)getContentPane()).setOpaque(false);
        refreshTree(getContentPane());
        updateShape(usedPerPixel);
        if (isShowing()) PlayerBackdrop.update(this,t);
        repaint();
    }

    private void updateShape() {
        var device = getGraphicsConfiguration().getDevice();
        updateShape(device.isWindowTranslucencySupported(GraphicsDevice.WindowTranslucency.PERPIXEL_TRANSLUCENT));
    }

    private void updateShape(boolean perPixel) {
        if (perPixel) {
            // 使用透明层抗锯齿绘制圆角，避免 SetWindowRgn 硬裁切在 HiDPI 底部圆角露出白线。
            if (getShape() != null) setShape(null);
            return;
        }
        var device = getGraphicsConfiguration().getDevice();
        if (!device.isWindowTranslucencySupported(GraphicsDevice.WindowTranslucency.PERPIXEL_TRANSPARENT))
            return;
        int d = Math.max(0,SaltAppearance.current().radius())*2;
        setShape(d == 0 ? null : new RoundRectangle2D.Double(0,0,getWidth(),getHeight(),d,d));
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

    private void closeWindow() {
        if (close.isEnabled()) dispose();
    }

    private void page(String title, int height, boolean withBack) {
        heading.setText(title);
        heading.setIcon(withBack ? null : icon(Glyph.SONGS, 23, ACCENT));
        back.setVisible(withBack);
        body.removeAll();
        body.setTransferHandler(null);
        status("", MUTED);
        if (cancel.getParent() == null) buttons.add(cancel, 0);
        cancel.setText("取消");
        submit = null;
        action.setEnabled(true);
        action.setVisible(false);
        var gc = getGraphicsConfiguration();
        Rectangle bounds = gc.getBounds();
        Insets insets = Toolkit.getDefaultToolkit().getScreenInsets(gc);
        int h = Math.min(height, bounds.height-insets.top-insets.bottom-8);
        int w = Math.min(WIDTH, bounds.width-insets.left-insets.right-8);
        int x = getX() + (getWidth()-w)/2;
        int y = getY() + (getHeight()-h)/2;
        setSize(w,h);
        updateShape();
        if (!isShowing()) setLocationRelativeTo(getOwner());
        else setLocation(Math.max(bounds.x+insets.left, Math.min(x,bounds.x+bounds.width-insets.right-w)),
                Math.max(bounds.y+insets.top, Math.min(y,bounds.y+bounds.height-insets.bottom-h)));
    }

    void open(Mode operation, String id) {
        mode = operation;
        if (mode == Mode.CREATE) showImport(null);
        else {
            page(mode == Mode.ADD ? "添加到已有歌单" : "导出 TXT 歌单", 406, false);
            body.add(label("正在读取歌单…", MUTED));
        }
        setVisible(true);
        if (mode != Mode.CREATE) load("正在读取曲库…", transfer::lists, lists -> select(lists, id), false);
    }

    static Path txtPath(String text) {
        text = text.strip();
        if (text.length()>1 && text.startsWith("\"") && text.endsWith("\""))
            text = text.substring(1,text.length()-1);
        Path file = Path.of(text);
        if (!file.isAbsolute() || file.getFileName() == null || !text.toLowerCase(Locale.ROOT).endsWith(".txt"))
            throw new IllegalArgumentException("请选择一个 TXT 文件，或粘贴完整文件路径。");
        return file.normalize();
    }

    private void pick(String saveName, Consumer<Path> selected) {
        load("正在选择文件…", () -> NativePicker.choose(this, saveName), file -> {
            if (file != null) selected.accept(txtPath(file.toString()));
        }, false);
    }

    void showImport(Playlists.ListInfo target) {
        targetList = target;
        boolean adding = target != null;
        var path = input("", "也可以在这里粘贴 TXT 文件路径");
        var text = SaltControls.textArea(true, BODY);
        text.getAccessibleContext().setAccessibleName("歌单内容，每行一首");
        var editor = card(0,12);
        editor.add(scroll(text));
        var fileTab = button("TXT 文件", null);
        var textTab = button("粘贴歌单", null);
        var tabs = grid(1,2,8);
        tabs.add(fileTab);
        tabs.add(textTab);
        var autoRecognize = checkBox("自动识别缺失歌曲", true);
        autoRecognize.setToolTipText("开启后，TXT 中找不到原路径时会自动按歌名匹配，并在存在相似歌曲时弹窗确认。");
        Consumer<Path> preview = file -> {
            if (busy) return;
            path.setText(file.toString());
            path.setCaretPosition(path.getText().length());
            boolean auto = autoRecognize.isSelected();
            load("正在匹配本机曲库…", () -> transfer.preview(file, target, auto), p -> openPreview(file, p), false);
        };
        Runnable browse = () -> pick(null, preview);
        var drop = card(0,12);
        drop.setCursor(HAND);
        var message = panel(8);
        var headline = label("拖放 TXT 歌单到这里", INK);
        headline.setHorizontalAlignment(SwingConstants.CENTER);
        headline.setFont(BODY.deriveFont(Font.BOLD,16f));
        headline.setIcon(icon(Glyph.FILE,40,ACCENT));
        headline.setHorizontalTextPosition(SwingConstants.CENTER);
        headline.setVerticalTextPosition(SwingConstants.BOTTOM);
        headline.setIconTextGap(14);
        var subtitle = note("每行一首，支持歌名、歌手 - 歌名、文件名或路径");
        subtitle.setHorizontalAlignment(SwingConstants.CENTER);
        message.add(headline);
        message.add(subtitle, BorderLayout.SOUTH);
        drop.setLayout(new GridBagLayout());
        drop.add(message);
        drop.addMouseListener(new MouseAdapter() {
            public void mouseClicked(MouseEvent e) {
                if (SwingUtilities.isLeftMouseButton(e) && e.getClickCount()==1 && !busy) browse.run();
            }
            public void mouseEntered(MouseEvent e) { foreground(headline,ACCENT); }
            public void mouseExited(MouseEvent e) { foreground(headline,INK); }
        });
        var handler = new TransferHandler() {
            @Override public boolean canImport(TransferSupport support) {
                return !busy && support.isDataFlavorSupported(DataFlavor.javaFileListFlavor);
            }
            @Override public boolean importData(TransferSupport support) {
                if (!canImport(support)) return false;
                try {
                    var files = (List<?>) support.getTransferable().getTransferData(DataFlavor.javaFileListFlavor);
                    if (files.size()!=1 || !(files.getFirst() instanceof File file))
                        throw new IllegalArgumentException("请一次拖入一个 TXT 文件。");
                    preview.accept(txtPath(file.toString()));
                    return true;
                } catch (Exception e) { error(e); return false; }
            }
        };
        drop.setTransferHandler(handler);
        Runnable showInput = () -> {
            if (busy) return;
            page(adding ? "添加歌曲" : "新建歌单", 432, false);
            var top = panel(10);
            top.add(tabs, BorderLayout.NORTH);
            var subRow = panel(8);
            subRow.add(note(adding ? "目标歌单   " + target.name() : "先预览匹配结果，确认后才会新建歌单。"), BorderLayout.CENTER);
            subRow.add(autoRecognize, BorderLayout.EAST);
            top.add(subRow);
            body.add(top, BorderLayout.NORTH);
            boolean paste = textTab.isSelected();
            fileTab.setSelected(!paste);
            if (paste) {
                body.add(editor);
                body.add(note("每行一首，可输入歌名、歌手 - 歌名、文件名或路径。"), BorderLayout.SOUTH);
                next("预览匹配结果", () -> {
                    String draft = text.getText();
                    if (draft.isBlank()) return;
                    text.setEditable(false);
                    boolean auto = autoRecognize.isSelected();
                    load("正在匹配本机曲库…", () -> {
                        try { return transfer.previewText(draft, target, auto); }
                        finally { EventQueue.invokeLater(() -> text.setEditable(true)); }
                    }, p -> openPreview(null, p), false);
                });
                action.setEnabled(!text.getText().isBlank());
                text.requestFocusInWindow();
            } else {
                body.setTransferHandler(handler);
                body.add(drop);
                body.add(path, BorderLayout.SOUTH);
                next(path.getText().isBlank() ? "选择文件" : "预览匹配结果", () -> {
                    if (path.getText().isBlank()) browse.run();
                    else try { preview.accept(txtPath(path.getText())); }
                    catch (IllegalArgumentException e) { error(e); path.requestFocusInWindow(); }
                });
            }
            refreshTree(body);
        };
        returnToInput = showInput;
        fileTab.addActionListener(e -> {
            if (!busy && textTab.isSelected()) { textTab.setSelected(false); showInput.run(); }
        });
        textTab.addActionListener(e -> {
            if (!busy && !textTab.isSelected()) { textTab.setSelected(true); showInput.run(); }
        });
        text.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            private void update() {
                if (busy || !textTab.isSelected()) return;
                action.setEnabled(!text.getText().isBlank());
                status("", MUTED);
            }
            public void changedUpdate(javax.swing.event.DocumentEvent e) { update(); }
            public void removeUpdate(javax.swing.event.DocumentEvent e) { update(); }
            public void insertUpdate(javax.swing.event.DocumentEvent e) { update(); }
        });
        listen(path, () -> {
            action.setText(path.getText().isBlank() ? "选择文件" : "预览匹配结果");
            if (!busy) status("",MUTED);
        });
        showInput.run();
    }

    private static JPanel rows(int count, IntFunction<String> line) {
        var p = card(0,5);
        if (count != 0) p.add(scroll(SaltControls.list(count,line,false)));
        else {
            var empty = note("没有可加入的歌曲");
            empty.setHorizontalAlignment(SwingConstants.CENTER);
            p.add(empty);
        }
        return p;
    }

    private void openPreview(Path file, Transfer.Preview preview) {
        showPreview(file, preview);
        if (!preview.result().suggestions().isEmpty()) {
            EventQueue.invokeLater(() -> {
                if (active.getAsBoolean() && isDisplayable()) promptSimilar(file, preview);
            });
        }
    }

    private void promptSimilar(Path file, Transfer.Preview preview) {
        var suggestions = preview.result().suggestions();
        if (suggestions.isEmpty()) return;
        var dialog = new SimilarDialog(this, suggestions);
        dialog.setVisible(true);
        if (!dialog.isConfirmed()) return;
        var chosen = dialog.selectedChoices();
        if (!chosen.isEmpty()) {
            showPreview(file, Transfer.applySuggestions(preview, chosen));
        }
    }

    void showPreview(Path file, Transfer.Preview preview) {
        showPreview(file, preview, null);
    }

    private void showPreview(Path file, Transfer.Preview preview, String preferredTab) {
        boolean adding = targetList != null;
        page(adding ? "确认添加歌曲" : "确认新建歌单", 512, true);
        var result = preview.result();
        var paths = preview.paths();
        List<String> autoIds = result.ids().stream().filter(id -> result.named().containsKey(id)).toList();
        var title = input(adding ? targetList.name() : file == null ? "我的歌单" :
                        file.getFileName().toString().replaceFirst("(?i)\\.txt$", ""),
                "请输入歌单名称");
        title.setEditable(!adding);
        title.setCaretPosition(0);
        var summary = panel(12);
        summary.add(field(adding ? "目标歌单" : "歌单名称", title), BorderLayout.NORTH);
        String counts = "待加入 " + paths.size() + " 首"
                + (autoIds.isEmpty() ? "" : "    ·    自动识别 " + autoIds.size() + " 首")
                + "    ·    未匹配 " + result.issues().size()
                + " 行    ·    重复 " + result.duplicates() + " 行"
                + (adding ? "    ·    已有 " + preview.existing() + " 首" : "");
        var stats = panel(8);
        stats.add(note(counts));
        stats.add(note(result.encoding()), BorderLayout.EAST);
        summary.add(stats);
        var content = panel(10);
        var ready = rows(paths.size(), i -> {
            var input = result.named().get(result.ids().get(i));
            return (i+1) + "     " + (input == null ? "" : SimilarDialog.formatQueryTitle(input) + "   →   ") + paths.get(i);
        });
        content.add(ready);

        boolean hasIssues = !result.issues().isEmpty();
        boolean hasAuto = !autoIds.isEmpty();
        if (hasIssues || hasAuto) {
            var cards = new CardLayout();
            var deck = new JPanel(cards);
            deck.setOpaque(false);
            deck.add(ready, "ready");

            var tabs = grid(1, 1 + (hasAuto ? 1 : 0) + (hasIssues ? 1 : 0), 8);
            var songs = button("将要加入", null);
            tabs.add(songs);
            var autoBtn = hasAuto ? button("自动识别（" + autoIds.size() + "）", null) : null;
            if (autoBtn != null) tabs.add(autoBtn);
            var issuesBtn = hasIssues ? button("跳过原因", null) : null;
            if (issuesBtn != null) tabs.add(issuesBtn);

            if (hasAuto) {
                var autoPanel = panel(8);
                var autoCard = card(0, 0);
                var autoList = new JPanel();
                autoList.setLayout(new BoxLayout(autoList, BoxLayout.Y_AXIS));
                background(autoList, CARD);
                autoList.setOpaque(true);
                for (String id : autoIds) {
                    String rawQuery = result.named().get(id);
                    String qTitle = SimilarDialog.formatQueryTitle(rawQuery);
                    var track = preview.tracksById().get(id);
                    String filePath = preview.allPaths().getOrDefault(id, track == null ? "" : track.path());
                    String matchedTitle = track != null ? SimilarDialog.formatTrack(track) : filePath;
                    String tip = SimilarDialog.queryTooltip(rawQuery);
                    String matchedTip = track != null
                            ? SimilarDialog.trackTooltip(track)
                            : (filePath == null ? "" : filePath);
                    String combinedTip = (qTitle + "  →  " + matchedTitle)
                            + (matchedTip.isEmpty() || matchedTip.equals(matchedTitle) ? "" : "\n" + matchedTip)
                            + (tip.isEmpty() || tip.equals(qTitle) ? "" : "\nTXT：" + tip.replace("\n", " · "));
                    var row = new JPanel(new BorderLayout(10, 0)) {
                        @Override protected void paintComponent(Graphics g) {
                            var t = SaltAppearance.current();
                            g.setColor(t.line());
                            g.fillRect(0, getHeight() - 1, getWidth(), 1);
                        }
                        @Override public JToolTip createToolTip() { return new ScriptToolTip(); }
                    };
                    row.setOpaque(false);
                    row.setBorder(new EmptyBorder(8, 12, 8, 10));
                    row.setMaximumSize(new Dimension(Integer.MAX_VALUE, 56));
                    var textCol = tipPanel(new BorderLayout(0, 2));
                    row.setToolTipText(combinedTip);
                    textCol.setToolTipText(combinedTip);
                    var mainLbl = label(qTitle + "   →   " + matchedTitle, INK);
                    mainLbl.setFont(SMALL);
                    mainLbl.setToolTipText(combinedTip);
                    var subLbl = note(filePath == null || filePath.isBlank() ? matchedTitle : filePath);
                    subLbl.setFont(SMALL.deriveFont(12f));
                    subLbl.setToolTipText(combinedTip);
                    textCol.add(mainLbl, BorderLayout.NORTH);
                    textCol.add(subLbl, BorderLayout.SOUTH);
                    var removeBtn = button("去除", () -> {
                        var nextPreview = Transfer.removeTracks(preview, java.util.Set.of(id));
                        boolean stillHasAuto = nextPreview.result().ids().stream()
                                .anyMatch(k -> nextPreview.result().named().containsKey(k));
                        showPreview(file, nextPreview, stillHasAuto ? "auto" : "ready");
                    });
                    removeBtn.setFont(SMALL);
                    removeBtn.setBorder(new EmptyBorder(0, 8, 0, 8));
                    removeBtn.setPreferredSize(new Dimension(60, 28));
                    var rightWrap = new JPanel(new GridBagLayout());
                    rightWrap.setOpaque(false);
                    rightWrap.add(removeBtn);
                    row.add(textCol, BorderLayout.CENTER);
                    row.add(rightWrap, BorderLayout.EAST);

                    MouseAdapter context = new MouseAdapter() {
                        private void maybePopup(MouseEvent e) {
                            if (!e.isPopupTrigger()) return;
                            var menu = SimilarDialog.themedPopup();
                            menu.add(SimilarDialog.menuRow("打开音乐所在位置", false, () -> {
                                menu.setVisible(false);
                                SimilarDialog.revealPath(filePath, msg -> status(msg, WARN));
                            }));
                            menu.add(SimilarDialog.menuRow("复制文件路径", false, () -> {
                                menu.setVisible(false);
                                SimilarDialog.copyPathText(filePath, ok -> status(ok ? "已复制文件路径" : "无法复制文件路径", ok ? ACCENT : WARN));
                            }));
                            menu.add(SimilarDialog.menuRow("去除此歌曲", false, () -> {
                                menu.setVisible(false);
                                var nextPreview = Transfer.removeTracks(preview, java.util.Set.of(id));
                                boolean stillHasAuto = nextPreview.result().ids().stream()
                                        .anyMatch(k -> nextPreview.result().named().containsKey(k));
                                showPreview(file, nextPreview, stillHasAuto ? "auto" : "ready");
                            }));
                            menu.show(e.getComponent(), e.getX(), e.getY());
                        }
                        @Override public void mousePressed(MouseEvent e) { maybePopup(e); }
                        @Override public void mouseReleased(MouseEvent e) { maybePopup(e); }
                    };
                    row.addMouseListener(context);
                    textCol.addMouseListener(context);
                    mainLbl.addMouseListener(context);
                    subLbl.addMouseListener(context);
                    autoList.add(row);
                }
                var scroller = scroll(autoList);
                scroller.getViewport().setOpaque(true);
                autoCard.add(scroller, BorderLayout.CENTER);
                autoPanel.add(autoCard, BorderLayout.CENTER);
                var clearAuto = button("去除全部自动识别（" + autoIds.size() + "）", () -> {
                    var nextPreview = Transfer.removeTracks(preview, new java.util.HashSet<>(autoIds));
                    showPreview(file, nextPreview, nextPreview.paths().isEmpty() ? "skipped" : "ready");
                });
                autoPanel.add(clearAuto, BorderLayout.SOUTH);
                deck.add(autoPanel, "auto");
            }

            if (hasIssues) {
                var skipped = panel(8);
                skipped.add(rows(result.issues().size(), i -> {
                    var issue = result.issues().get(i);
                    return "第 " + issue.line() + " 行    " + issue.reason() + "    " + issue.text();
                }));
                var save = button("另存未匹配条目…", () -> pick("未匹配条目.txt", dest ->
                        load("正在保存…", () -> {
                            transfer.saveIssues(dest, result.issues());
                            return dest;
                        }, path -> status("已另存未匹配条目", ACCENT), true)));
                save.setIcon(icon(Glyph.SAVE,17,INK));
                skipped.add(save, BorderLayout.SOUTH);
                deck.add(skipped, "skipped");
            }

            Consumer<String> toggle = tab -> {
                songs.setSelected("ready".equals(tab));
                if (autoBtn != null) autoBtn.setSelected("auto".equals(tab));
                if (issuesBtn != null) issuesBtn.setSelected("skipped".equals(tab));
                cards.show(deck, tab);
            };
            songs.addActionListener(e -> toggle.accept("ready"));
            if (autoBtn != null) autoBtn.addActionListener(e -> toggle.accept("auto"));
            if (issuesBtn != null) issuesBtn.addActionListener(e -> toggle.accept("skipped"));
            String initial = preferredTab;
            if (initial == null || ("auto".equals(initial) && !hasAuto) || ("skipped".equals(initial) && !hasIssues)) {
                initial = paths.isEmpty() && hasIssues ? "skipped" : "ready";
            }
            toggle.accept(initial);
            content.add(tabs, BorderLayout.NORTH);
            content.add(deck);
        }
        body.add(summary,BorderLayout.NORTH);
        body.add(content);
        String hint = adding ? "已有歌曲会跳过。新增歌曲按歌单设置排序，默认显示在前。" : "按上方顺序新建歌单，已有歌单保持不变。";
        if (paths.isEmpty()) hint = preview.existing()==0 ? "请先将音乐扫描到本机曲库，再重新导入。" : "匹配到的歌曲均已在歌单中。";
        if (!result.suggestions().isEmpty()) {
            var hintBar = panel(8);
            hintBar.add(note(hint), BorderLayout.CENTER);
            var reviewHint = button("确认相似歌曲（" + result.suggestions().size() + "）",
                    () -> promptSimilar(file, preview));
            reviewHint.setFont(SMALL);
            reviewHint.setPreferredSize(new Dimension(148, 28));
            hintBar.add(reviewHint, BorderLayout.EAST);
            body.add(hintBar, BorderLayout.SOUTH);
        } else {
            body.add(note(hint), BorderLayout.SOUTH);
        }
        next(adding ? "添加歌曲" : "新建歌单", () -> {
            String name = title.getText().strip();
            if (name.isEmpty() || paths.isEmpty()) return;
            if (adding) {
                load("正在添加歌曲…", () -> transfer.add(targetList, result.ids()),
                        n -> done(n == 0 ? "没有需要添加的歌曲" : "已添加到歌单", name, n), true);
            } else {
                title.setEditable(false);
                load("正在新建歌单…", () -> {
                    try { transfer.create(name, result.ids()); }
                    finally { EventQueue.invokeLater(() -> title.setEditable(true)); }
                    return name;
                }, n -> done("歌单已新建", n, paths.size()), true);
            }
        });
        action.setEnabled(!paths.isEmpty() && !title.getText().isBlank());
        listen(title, () -> action.setEnabled(!busy && !paths.isEmpty() && !title.getText().isBlank()));
        if (!adding) title.requestFocusInWindow();
    }

    void select(List<Playlists.ListInfo> lists, String id) {
        if (lists.isEmpty()) throw new IllegalArgumentException("没有可选的歌单，请先新建歌单。");
        if (id != null) {
            readPlaylist(lists.stream().filter(p -> id.equals(p.id())).findFirst()
                    .orElseThrow(() -> new IllegalArgumentException("歌单已变更，请重新打开。")));
            return;
        }
        page(mode == Mode.ADD ? "添加到已有歌单" : "导出 TXT 歌单", 414, false);
        var names = SaltControls.list(lists.size(), i -> lists.get(i).name(), true);
        names.setSelectedIndex(0);
        var box = card(0,5);
        box.add(scroll(names));
        body.add(note("选择歌单"), BorderLayout.NORTH);
        body.add(box);
        next("继续", () -> {
            if (!names.isSelectionEmpty()) readPlaylist(lists.get(names.getSelectedIndex()));
        });
        names.addMouseListener(new MouseAdapter() {
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount()==2 && SwingUtilities.isLeftMouseButton(e)) action.doClick();
            }
        });
        names.requestFocusInWindow();
    }

    private void readPlaylist(Playlists.ListInfo playlist) {
        if (mode == Mode.ADD) showImport(playlist);
        else load("正在读取歌单曲目…", () -> transfer.tracks(playlist.id()),
                tracks -> showExportTracks(playlist.name(), tracks), false);
    }

    private static TextArea textArea() {
        return SaltControls.textArea(false, SMALL);
    }

    private static boolean hasLocalPath(PlaylistText.Track track) {
        if (track.path() == null || track.path().isBlank()) return false;
        try {
            return Path.of(track.path().strip()).isAbsolute();
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    void showExport(String name, List<String> paths) {
        var tracks = new java.util.ArrayList<PlaylistText.Track>(paths.size());
        for (int i = 0; i < paths.size(); i++) tracks.add(new PlaylistText.Track(Integer.toString(i), paths.get(i)));
        showExportTracks(name, tracks);
    }

    void showExportTracks(String name, List<PlaylistText.Track> tracks) {
        page("导出 TXT 歌单", 494, false);
        var localPaths = new java.util.ArrayList<String>(tracks.size());
        int missingPaths = 0;
        for (var track : tracks) {
            if (hasLocalPath(track)) localPaths.add(track.path());
            else missingPaths++;
        }
        int missingCount = missingPaths;
        var source = input(localPaths.isEmpty() ? "" : musicRoot(localPaths), "电脑音乐目录");
        var target = input("/storage/emulated/0/Music", "留空则导出相对路径");
        var top = panel(13);
        var info = panel(8);
        var nameLbl = label(name, INK);
        nameLbl.setToolTipText(name);
        info.add(nameLbl);
        info.add(note(tracks.size() + " 首歌曲" + (missingCount > 0 ? "  ·  无路径 " + missingCount + " 首" : "")),
                BorderLayout.EAST);
        top.add(info, BorderLayout.NORTH);
        var phone = button("手机路径", null);
        var pc = button("电脑原路径", null);
        var namesOnly = button("仅歌名", null);
        phone.setIcon(icon(Glyph.PHONE, 17, INK));
        pc.setIcon(icon(Glyph.PC, 17, INK));
        namesOnly.setIcon(icon(Glyph.SONGS, 17, INK));
        var toggle = grid(1, 3, 8);
        toggle.add(phone);
        toggle.add(pc);
        toggle.add(namesOnly);
        top.add(toggle);
        var inputs = grid(2, 1, 10);
        inputs.add(field("电脑音乐目录", source));
        inputs.add(field("手机对应目录", target));
        top.add(inputs, BorderLayout.SOUTH);
        var sample = textArea();
        var preview = panel(8);
        var previewLabel = note("路径预览（前 3 首）");
        var samplePanel = card(0, 10);
        samplePanel.add(scroll(sample));
        preview.add(previewLabel, BorderLayout.NORTH);
        preview.add(samplePanel);
        var hint = note("");
        preview.add(hint, BorderLayout.SOUTH);
        body.add(top, BorderLayout.NORTH);
        body.add(preview);
        var currentMode = new ExportMode[]{missingCount > 0 ? ExportMode.NAMES : ExportMode.MOBILE};
        next("另存为…", () -> {
            ExportMode selected = currentMode[0];
            if (selected == ExportMode.NAMES) {
                pick(fileName(name), dest -> load("正在保存…", () -> {
                    transfer.saveNames(dest, tracks);
                    return dest;
                }, path -> done("已导出 TXT 歌单", path.toString(), tracks.size()), true));
                return;
            }
            String from = selected == ExportMode.MOBILE ? source.getText().strip() : "";
            String to = selected == ExportMode.MOBILE ? target.getText().strip() : "";
            pick(fileName(name), dest -> load("正在保存…", () -> {
                transfer.save(dest, localPaths, from, to);
                return dest;
            }, path -> done("已导出 TXT 歌单", path.toString(), tracks.size()), true));
        });
        Runnable refresh = () -> {
            ExportMode selected = currentMode[0];
            phone.setSelected(selected == ExportMode.MOBILE);
            pc.setSelected(selected == ExportMode.PC);
            namesOnly.setSelected(selected == ExportMode.NAMES);
            inputs.setVisible(selected == ExportMode.MOBILE);
            previewLabel.setText(selected == ExportMode.NAMES ? "内容预览（前 3 首）" : "路径预览（前 3 首）");
            try {
                if (selected == ExportMode.NAMES) {
                    hint.setText("仅导出歌名（不带路径），可直接粘贴导入或分享，兼容无本地路径的曲目。");
                    // 校验整份歌单是否均可生成文本，预览仅展示前 3 首。
                    PlaylistText.exportNames(tracks);
                    sample.setText(PlaylistText.exportNames(tracks.subList(0, Math.min(3, tracks.size()))));
                } else {
                    if (missingCount > 0) {
                        hint.setText("当前歌单含缺少本机路径的曲目，可切换到「仅歌名」导出。");
                        throw new IllegalArgumentException(
                                "有 " + missingCount + " 首歌曲缺少本机路径，无法按路径导出。可切换到「仅歌名」导出。");
                    }
                    if (selected == ExportMode.MOBILE) {
                        boolean relative = target.getText().isBlank();
                        hint.setText(relative
                                ? "手机对应目录已留空，将导出相对路径（无前缀）。仅导出文本，不复制音乐文件。"
                                : "请核对手机上的实际目录。手机对应目录留空可导出相对路径。");
                        if (source.getText().isBlank())
                            throw new IllegalArgumentException("请填写电脑音乐目录；不需要前缀可将手机对应目录留空，或切换其他模式。");
                        sample.setText(PlaylistText.export(localPaths.subList(0, Math.min(3, localPaths.size())),
                                source.getText(), target.getText()));
                    } else {
                        hint.setText("保留 Windows 路径，适用于本机备份。");
                        sample.setText(PlaylistText.export(localPaths.subList(0, Math.min(3, localPaths.size())),
                                "", ""));
                    }
                }
                foreground(sample, INK);
                action.setEnabled(!busy);
            } catch (IllegalArgumentException e) {
                sample.setText(e.getMessage());
                foreground(sample, WARN);
                action.setEnabled(false);
            }
            sample.setCaretPosition(0);
            top.revalidate();
        };
        phone.addActionListener(e -> { currentMode[0] = ExportMode.MOBILE; refresh.run(); });
        pc.addActionListener(e -> { currentMode[0] = ExportMode.PC; refresh.run(); });
        namesOnly.addActionListener(e -> { currentMode[0] = ExportMode.NAMES; refresh.run(); });
        listen(source, refresh);
        listen(target, refresh);
        refresh.run();
    }

    static String fileName(String name) {
        String base = name.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "_").strip().replaceFirst("[ .]+$", "");
        if (base.isEmpty()) base = "歌单";
        if (base.matches("(?i)(CON|AUX|NUL|PRN|COM[1-9]|LPT[1-9])(\\..*)?")) base = "_" + base;
        return base + ".txt";
    }

    // 单专辑歌单的最近公共目录常常是专辑本身，优先保留 Music 以下的艺术家和专辑目录。
    static String musicRoot(List<String> paths) {
        String common = PlaylistText.suggestRoot(paths);
        if (!common.isBlank()) {
            for (Path p = Path.of(common); p != null && p.getFileName() != null; p = p.getParent()) {
                String name = p.getFileName().toString();
                if ("Music".equalsIgnoreCase(name) || "音乐".equals(name)) return p.toString();
            }
        }
        return common;
    }


    void done(String message, String detail, int count) {
        page(message, 254, false);
        heading.setIcon(icon(Glyph.CHECK,22,ACCENT));
        body.add(label("共 " + count + " 首", MUTED), BorderLayout.NORTH);
        var text = textArea();
        text.setText(detail);
        var box = card(0,12);
        box.add(scroll(text));
        body.add(box);
        buttons.remove(cancel);
        next("完成", this::dispose);
    }

    private void next(String title, Runnable click) {
        submit = click;
        action.setText(title);
        action.setVisible(true);
        getContentPane().revalidate();
        getContentPane().repaint();
    }

    private void status(String text, Tone color) {
        status.setVisible(!text.isBlank());
        status.setText(text);
        foreground(status,color);
    }

    private void error(Throwable failure) {
        String message = failure instanceof TimeoutException ? "读取曲库超时，请稍后再试。" : failure.getMessage();
        if (message == null || message.isBlank()) message = failure.getClass().getSimpleName();
        if (action.isVisible()) status(message, WARN);
        else {
            body.removeAll();
            var area = textArea();
            background(area,BG);
            area.setText(message);
            foreground(area,WARN);
            body.add(area);
            cancel.setText("关闭");
            body.revalidate();
            body.repaint();
        }
    }

    private <T> void load(String message, Callable<T> work, Consumer<T> show, boolean writing) {
        if (busy || !active.getAsBoolean() || !isDisplayable()) return;
        busy = true;
        boolean wasEnabled = action.isEnabled();
        status(message, ACCENT);
        action.setEnabled(false);
        back.setEnabled(false);
        cancel.setEnabled(!writing);
        close.setEnabled(!writing);
        setDefaultCloseOperation(writing ? DO_NOTHING_ON_CLOSE : DISPOSE_ON_CLOSE);
        new SwingWorker<T, Void>() {
            protected T doInBackground() throws Exception { return work.call(); }
            protected void done() {
                if (!active.getAsBoolean() || !isDisplayable()) return;
                busy = false;
                action.setEnabled(wasEnabled);
                cancel.setEnabled(true);
                close.setEnabled(true);
                back.setEnabled(true);
                setDefaultCloseOperation(DISPOSE_ON_CLOSE);
                status("", MUTED);
                try {
                    show.accept(get());
                } catch (Exception | LinkageError e) {
                    error(e instanceof ExecutionException ? e.getCause() : e);
                }
            }
        }.execute();
    }
}

