package salt.txt;

import java.io.IOException;
import java.net.URI;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.Normalizer;
import java.util.*;

import static java.nio.charset.StandardCharsets.*;

/** 手机端 TXT、手写歌单和粘贴内容共用匹配流程，不访问清单里的文件或网络位置。 */
final class PlaylistText {
    record Track(String id, String path, String title, String artist) {
        Track(String id, String path) { this(id, path, "", ""); }
    }
    record Issue(int line, String text, String reason) {}
    record Suggestion(int line, String query, String reason, List<Track> candidates) {}
    record Result(List<String> ids, List<Issue> issues, int duplicates, String encoding,
                  Map<String, String> named, List<Suggestion> suggestions, Map<String, Integer> lines) {
        Result(List<String> ids, List<Issue> issues, int duplicates, String encoding) {
            this(ids, issues, duplicates, encoding, Map.of(), List.of(), Map.of());
        }
        Result(List<String> ids, List<Issue> issues, int duplicates, String encoding, Map<String, String> named) {
            this(ids, issues, duplicates, encoding, named, List.of(), Map.of());
        }
    }
    private record Decoded(String text, String encoding) {}
    private record Candidate(String id, Path path) {}

    private static final int MAX_BYTES = 16 * 1024 * 1024;
    private static final int MAX_LINES = 200_000;

    private PlaylistText() {}

    static Result read(Path txt, List<Track> library) throws IOException {
        return read(txt, library, true);
    }

    static Result read(Path txt, List<Track> library, boolean autoRecognize) throws IOException {
        return scan(decode(txt), txt.toAbsolutePath().getParent(), library, autoRecognize);
    }

    static Result readText(String text, List<Track> library) throws IOException {
        return readText(text, library, true);
    }

    static Result readText(String text, List<Track> library, boolean autoRecognize) throws IOException {
        if (text == null || text.isBlank()) throw new IOException("请先输入歌名，每行一首。");
        if (text.length() > MAX_BYTES || text.getBytes(UTF_8).length > MAX_BYTES)
            throw new IOException("内容超过 16 MiB，请分批导入。");
        if (text.indexOf(0) >= 0) throw new IOException("输入中有空字符，请粘贴纯文本。");
        if (text.startsWith("\uFEFF")) text = text.substring(1);
        return scan(new Decoded(text, "文本"), null, library, autoRecognize);
    }

    private static Result scan(Decoded decoded, Path base, List<Track> library, boolean autoRecognize) throws IOException {
        // Windows Path 自带大小写不敏感的比较。只在同名文件之间比较目录。
        Map<Path, List<Candidate>> index = new HashMap<>();
        var names = new SongIndex();
        Map<String,String> named = new HashMap<>();
        for (Track track : library) {
            if (track.id() == null || track.id().isBlank()) continue;
            try {
                Path path = key(localFile(track.path()));
                names.add(track,path.getFileName().toString());
                index.computeIfAbsent(path.getFileName(), k -> new ArrayList<>())
                        .add(new Candidate(track.id(), path));
            } catch (IllegalArgumentException ignored) {
                // 非本地曲目不能用于匹配。其余曲目仍可正常导入。
            }
        }

        Set<String> ids = new LinkedHashSet<>();
        List<Issue> issues = new ArrayList<>();
        Map<String, Integer> linesById = new HashMap<>();
        record Unmatched(int line, String raw, String filename) {}
        List<Unmatched> unmatched = new ArrayList<>();
        int duplicates = 0;
        int line = 0;
        var lines = decoded.text().lines().iterator();
        while (lines.hasNext()) {
            if (++line > MAX_LINES) throw new IOException("歌单超过 20 万行，请分批导入");
            String raw = lines.next();
            if (raw.isBlank()) continue;
            Path requested = null;
            try {
                requested = key(parse(raw));
            } catch (IllegalArgumentException ignored) {
                // 歌名可以含 Windows 路径中不允许的标点。
            }
            String reqName = requested == null ? null : requested.getFileName().toString();
            var candidates = requested == null ? null : index.get(requested.getFileName());
            String id = candidates != null ? match(requested, base, candidates)
                    : (autoRecognize || base == null ? names.find(raw, reqName) : null);
            if (id == null && candidates == null) {
                issues.add(new Issue(line, raw, "本地曲库未匹配到歌曲"));
                if (autoRecognize) unmatched.add(new Unmatched(line, raw, reqName));
            } else if (id == null || id.isEmpty()) {
                issues.add(new Issue(line, raw, "同名曲目不唯一，请补充歌手或路径"));
                if (autoRecognize) unmatched.add(new Unmatched(line, raw, reqName));
            } else if (!ids.add(id)) {
                duplicates++;
            } else {
                linesById.put(id, line);
                if (candidates == null) named.put(id, raw.strip());
            }
        }
        List<Suggestion> suggestions = new ArrayList<>();
        if (autoRecognize) {
            for (Unmatched miss : unmatched) {
                var suggested = names.suggest(miss.raw(), miss.filename(), ids);
                if (!suggested.isEmpty()) {
                    List<Track> tracks = suggested.stream().map(SongIndex.CandidateMatch::track).toList();
                    suggestions.add(new Suggestion(miss.line(), miss.raw().strip(), suggested.getFirst().reason(), tracks));
                }
            }
        }
        return new Result(List.copyOf(ids), List.copyOf(issues), duplicates, decoded.encoding(),
                Map.copyOf(named), List.copyOf(suggestions), Map.copyOf(linesById));
    }

    /** 将用户在预览页「自动识别」中手动去除的曲目移出待加入列表，并记入跳过原因。 */
    static Result removeMatched(Result base, Set<String> removeIds) {
        if (removeIds == null || removeIds.isEmpty()) return base;
        List<String> keptIds = new ArrayList<>(base.ids().size());
        Map<String, String> named = new HashMap<>(base.named());
        Map<String, Integer> lines = new HashMap<>(base.lines());
        List<Issue> issues = new ArrayList<>(base.issues());
        boolean changed = false;
        int fallbackLine = 1_000_000;
        for (String id : base.ids()) {
            if (removeIds.contains(id)) {
                changed = true;
                String raw = named.remove(id);
                Integer lineObj = lines.remove(id);
                int line = lineObj != null ? lineObj : fallbackLine++;
                issues.add(new Issue(line, raw == null ? id : raw, "已手动去除"));
            } else {
                keptIds.add(id);
            }
        }
        if (!changed) return base;
        issues.sort(Comparator.comparingInt(Issue::line));
        return new Result(List.copyOf(keptIds), List.copyOf(issues), base.duplicates(),
                base.encoding(), Map.copyOf(named), base.suggestions(), Map.copyOf(lines));
    }

    /** 将用户在相似歌曲确认弹窗中同意的条目按原始行顺序合并进结果。 */
    static Result applySuggestions(Result base, Map<Integer, Track> accepted) {
        if (accepted == null || accepted.isEmpty()) return base;
        record Placed(int line, String id) {}
        List<Placed> ordered = new ArrayList<>();
        int fallbackLine = 1_000_000;
        for (String id : base.ids()) {
            ordered.add(new Placed(base.lines().getOrDefault(id, fallbackLine++), id));
        }
        Map<Integer, Suggestion> byLine = new HashMap<>();
        for (Suggestion s : base.suggestions()) byLine.put(s.line(), s);
        Map<String, String> named = new HashMap<>(base.named());
        Set<Integer> resolvedLines = new HashSet<>();
        for (var entry : accepted.entrySet()) {
            int line = entry.getKey();
            Track track = entry.getValue();
            if (track == null || track.id() == null || track.id().isBlank()) continue;
            resolvedLines.add(line);
            ordered.add(new Placed(line, track.id()));
            Suggestion s = byLine.get(line);
            if (s != null) named.putIfAbsent(track.id(), s.query());
        }
        ordered.sort(Comparator.comparingInt(Placed::line));
        Set<String> merged = new LinkedHashSet<>();
        Map<String, Integer> lines = new HashMap<>();
        int addedDupes = 0;
        for (Placed p : ordered) {
            if (!merged.add(p.id())) addedDupes++;
            else lines.put(p.id(), p.line());
        }
        List<Issue> remainingIssues = base.issues().stream()
                .filter(i -> !resolvedLines.contains(i.line())).toList();
        List<Suggestion> remainingSuggestions = base.suggestions().stream()
                .filter(s -> !resolvedLines.contains(s.line())).toList();
        return new Result(List.copyOf(merged), remainingIssues, base.duplicates() + addedDupes,
                base.encoding(), Map.copyOf(named), remainingSuggestions, Map.copyOf(lines));
    }

    private static Path key(Path path) {
        return Path.of(Normalizer.normalize(path.toString(), Normalizer.Form.NFC));
    }

    private static String match(Path requested, Path base, List<Candidate> candidates) {
        if (candidates.size() == 1) return candidates.getFirst().id();
        // 安卓绝对路径在 Windows 下没有盘符，不能擅自补上 TXT 所在盘符。
        Path exact = base != null && requested.getRoot() == null ? key(base.resolve(requested).normalize()) : requested;
        String id = null;
        int best = 0;
        for (Candidate candidate : candidates) {
            Path path = candidate.path();
            int score = path.equals(exact) ? Integer.MAX_VALUE : commonSuffix(path, requested);
            if (score > best) {
                best = score;
                id = candidate.id();
            } else if (score == best && !candidate.id().equals(id)) {
                id = null;
            }
        }
        return id;
    }

    private static int commonSuffix(Path a, Path b) {
        int i = a.getNameCount(), j = b.getNameCount(), n = 0;
        while (n < i && n < j && a.getName(i - n - 1).equals(b.getName(j - n - 1))) n++;
        return n;
    }

    private static Decoded decode(Path txt) throws IOException {
        byte[] data;
        try (var input = Files.newInputStream(txt)) {
            data = input.readNBytes(MAX_BYTES + 1);
        }
        if (data.length > MAX_BYTES) throw new IOException("歌单超过 16 MiB，请分批导入");
        ByteBuffer bytes = ByteBuffer.wrap(data);
        Charset charset = UTF_8;
        if (bytes.remaining() >= 2 && bytes.getShort(0) == (short) 0xFFFE) {
            charset = UTF_16LE;
            bytes.position(2);
        } else if (bytes.remaining() >= 2 && bytes.getShort(0) == (short) 0xFEFF) {
            charset = UTF_16BE;
            bytes.position(2);
        } else if (bytes.remaining() >= 3 && bytes.getShort(0) == (short) 0xEFBB && data[2] == (byte) 0xBF) {
            bytes.position(3);
        }
        String text;
        try {
            int start = bytes.position();
            try {
                text = charset.newDecoder().decode(bytes).toString();
            } catch (CharacterCodingException e) {
                if (start != 0 || !Charset.isSupported("GB18030")) throw e;
                charset = Charset.forName("GB18030");
                text = charset.newDecoder().decode(bytes.rewind()).toString();
            }
        } catch (CharacterCodingException e) {
            throw new IOException("无法识别 TXT 编码，请另存为 UTF-8 后重试", e);
        }
        if (text.indexOf(0) >= 0) throw new IOException("内容含空字符，请确认是 UTF-8 文本或带 BOM 的 UTF-16 文本");
        return new Decoded(text, charset.name());
    }

    private static Path parse(String raw) {
        if (raw == null || raw.isBlank() || raw.indexOf('\n') >= 0 || raw.indexOf('\r') >= 0)
            throw new IllegalArgumentException("路径为空或包含换行");
        String text = raw.strip();
        if (text.length() >= 2 && text.startsWith("\"") && text.endsWith("\""))
            text = text.substring(1, text.length() - 1);
        if (text.regionMatches(true, 0, "file:", 0, 5)) {
            URI uri = URI.create(text.replace(" ", "%20"));
            if (uri.getPath() == null || uri.getQuery() != null || uri.getFragment() != null)
                throw new IllegalArgumentException("无效的 file URI");
            text = uri.getPath();
            if (uri.getAuthority() != null && !uri.getAuthority().equalsIgnoreCase("localhost"))
                text = "//" + uri.getAuthority() + text;
            else if (text.matches("/[A-Za-z]:/.*")) text = text.substring(1);
        }
        if (text.isBlank() || text.endsWith("/") || text.endsWith("\\"))
            throw new IllegalArgumentException("缺少文件名");
        Path path = Path.of(text);
        if (path.getFileName() == null || Set.of(".", "..").contains(path.getFileName().toString()))
            throw new IllegalArgumentException("缺少文件名");
        return path.normalize();
    }

    private static Path localFile(String raw) {
        Path path = parse(raw);
        if (!path.isAbsolute()) throw new IllegalArgumentException("曲库路径必须是绝对路径");
        return path;
    }

    static String suggestRoot(List<String> paths) {
        Path root = null;
        for (String raw : paths) {
            Path file;
            try {
                file = localFile(raw);
            } catch (IllegalArgumentException e) {
                return "";
            }
            if (root == null) root = file.getParent();
            while (root != null && !file.getParent().startsWith(root)) root = root.getParent();
            if (root == null) return "";
        }
        return root == null ? "" : root.toString();
    }

    /** 两个目录均为空时保留本机路径。只填电脑目录时导出相对路径。手机路径使用正斜杠，行间仅一个 LF。 */
    static String export(List<String> paths, String windowsRoot, String androidRoot) {
        if (paths.isEmpty()) throw new IllegalArgumentException("歌单中没有可导出的歌曲");
        Path source = null;
        String target = androidRoot.strip();
        if (!windowsRoot.isBlank() || !target.isEmpty()) {
            source = Path.of(windowsRoot.strip()).normalize();
            if (!source.isAbsolute()) throw new IllegalArgumentException("请输入电脑音乐目录的绝对路径");
            if (!target.isEmpty()) {
                if (!target.startsWith("/") || target.contains("//") || target.contains("\\")
                        || target.chars().anyMatch(Character::isISOControl)
                        || Arrays.stream(target.split("/")).anyMatch(s -> s.equals(".") || s.equals("..")))
                    throw new IllegalArgumentException("请输入手机音乐目录的绝对路径，例如 /storage/emulated/0/Music");
                if (!target.endsWith("/")) target += "/";
            }
        }
        StringJoiner output = new StringJoiner("\n");
        Set<Path> seen = new HashSet<>();
        for (String raw : paths) {
            Path file = localFile(raw);
            if (!seen.add(key(file))) throw new IllegalArgumentException("多首曲目使用同一路径，TXT 无法区分：" + file);
            if (source == null) {
                output.add(file.toString());
            } else {
                if (!file.startsWith(source) || file.equals(source))
                    throw new IllegalArgumentException("曲目不在所选电脑音乐目录下：" + file);
                output.add(target + source.relativize(file).toString().replace('\\', '/'));
            }
        }
        return output.toString();
    }

    private static String singleLine(String text) {
        if (text == null) return "";
        return text.replace("\r\n", " ").replace('\r', ' ').replace('\n', ' ').strip();
    }

    /** 仅导出歌名（无路径），优先「歌手 - 歌名」，缺标签时回退去扩展名文件名，兼容空路径曲目。 */
    static String exportNames(List<Track> tracks) {
        if (tracks.isEmpty()) throw new IllegalArgumentException("歌单中没有可导出的歌曲");
        StringJoiner output = new StringJoiner("\n");
        int missing = 0;
        for (Track track : tracks) {
            String title = singleLine(track.title());
            String artist = singleLine(track.artist());
            String line;
            if (!title.isEmpty() && !artist.isEmpty()) {
                line = artist + " - " + title;
            } else if (!title.isEmpty()) {
                line = title;
            } else {
                line = "";
                String rawPath = track.path();
                if (rawPath != null && !rawPath.isBlank()) {
                    try {
                        Path parsed = parse(rawPath);
                        line = singleLine(SongIndex.stripExtension(parsed.getFileName().toString()));
                    } catch (IllegalArgumentException ignored) {
                        int slash = Math.max(rawPath.lastIndexOf('/'), rawPath.lastIndexOf('\\'));
                        String tail = slash >= 0 ? rawPath.substring(slash + 1) : rawPath;
                        line = singleLine(SongIndex.stripExtension(tail));
                    }
                }
            }
            if (line.isEmpty()) missing++;
            else output.add(line);
        }
        if (missing != 0) throw new IllegalArgumentException("有 " + missing + " 首歌曲既无歌名也无本机路径，无法导出。");
        return output.toString();
    }
}
